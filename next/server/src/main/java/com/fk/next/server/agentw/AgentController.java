package com.fk.next.server.agentw;

import com.fk.next.server.port.AgentPort;
import com.fk.next.server.web.SseProtocol;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Sinks;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Agent 工作台端点(M2-E):
 *   GET/POST/PUT/DELETE /api/agents[...]        CRUD(系统 ADMIN)
 *   POST /api/agents/{id}/run                   SSE 运行(input → 自定义 agent 流式回答)
 *   GET  /api/agents/{id}/skill.zip             Skills 可移植包(agent.json + SKILL.md)
 *   POST /api/agents/import                     导入 agent.json 体
 */
@RestController
@RequestMapping("/api/agents")
public class AgentController {

    private final AgentWorkbenchRepository repo;
    private final AgentWorkbenchService workbench;
    private final AgentPort agentPort;

    public AgentController(AgentWorkbenchRepository repo, AgentWorkbenchService workbench, AgentPort agentPort) {
        this.repo = repo;
        this.workbench = workbench;
        this.agentPort = agentPort;
    }

    @GetMapping
    public List<Map<String, Object>> list(HttpServletRequest request) {
        requireAdmin(request);
        return repo.list(false);
    }

    @PostMapping
    public Map<String, Object> create(@RequestBody Map<String, String> body, HttpServletRequest request) {
        requireAdmin(request);
        String name = body.getOrDefault("name", "").strip();
        if (name.isEmpty() || name.contains("-")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "name required and must not contain '-'");
        }
        if (repo.findByName(name) != null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "agent name exists: " + name);
        }
        String id = repo.create(name, body.getOrDefault("kind", "CUSTOM"),
                body.getOrDefault("sysPrompt", "你是企业知识工作助手。"),
                body.getOrDefault("tools", "kb_search"), body.get("spaceId"),
                String.valueOf(request.getAttribute("username")));
        workbench.register(repo.find(id));
        return repo.find(id);
    }

    @PutMapping("/{id}")
    public Map<String, Object> update(@PathVariable String id, @RequestBody Map<String, Object> body,
                                      HttpServletRequest request) {
        requireAdmin(request);
        Map<String, Object> cur = repo.find(id);
        if (cur == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "agent not found");
        boolean enabled = body.get("enabled") == null
                ? ((Number) cur.get("enabled")).intValue() == 1
                : Boolean.parseBoolean(String.valueOf(body.get("enabled")));
        repo.update(id,
                String.valueOf(body.getOrDefault("name", cur.get("name"))),
                String.valueOf(body.getOrDefault("kind", cur.get("kind"))),
                String.valueOf(body.getOrDefault("sysPrompt", cur.get("sys_prompt"))),
                String.valueOf(body.getOrDefault("tools", cur.get("tools"))),
                body.get("spaceId") == null ? null : String.valueOf(body.get("spaceId")),
                enabled);
        Map<String, Object> fresh = repo.find(id);
        if (enabled) workbench.register(fresh);
        else workbench.unregister(String.valueOf(fresh.get("name")));
        return fresh;
    }

    @DeleteMapping("/{id}")
    public Map<String, Object> delete(@PathVariable String id, HttpServletRequest request) {
        requireAdmin(request);
        Map<String, Object> cur = repo.find(id);
        if (cur != null) workbench.unregister(String.valueOf(cur.get("name")));
        return Map.of("ok", repo.delete(id) > 0);
    }

    @PostMapping(value = "/{id}/run", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<String> run(@PathVariable String id, @RequestBody Map<String, String> body) {
        Map<String, Object> agent = repo.find(id);
        if (agent == null || ((Number) agent.get("enabled")).intValue() != 1) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "agent not found/enabled");
        }
        String input = body.getOrDefault("input", "");
        String sessionId = "custom-" + agent.get("name") + "-" + System.nanoTime();
        Sinks.Many<String> sink = Sinks.many().unicast().onBackpressureBuffer();
        StringBuilder answer = new StringBuilder();
        agentPort.ask(sessionId, input, event -> {
            String payload = SseProtocol.render(event);
            if (payload != null) sink.tryEmitNext(payload);
            if (event.type() == AgentPort.AgentStreamEvent.Type.TEXT_DONE && event.text() != null) {
                answer.setLength(0);
                answer.append(event.text());
            }
            if (event.type() == AgentPort.AgentStreamEvent.Type.RUN_FINISHED
                    || event.type() == AgentPort.AgentStreamEvent.Type.RUN_ERROR) {
                sink.tryEmitComplete();
            }
        });
        return sink.asFlux();
    }

    @GetMapping("/{id}/skill.zip")
    public void skillZip(@PathVariable String id, HttpServletResponse response) throws java.io.IOException {
        Map<String, Object> agent = repo.find(id);
        if (agent == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "agent not found");
        response.setContentType("application/zip");
        response.setHeader("Content-Disposition",
                "attachment; filename=\"" + agent.get("name") + "-skill.zip\"");
        try (ZipOutputStream zip = new ZipOutputStream(response.getOutputStream(), StandardCharsets.UTF_8)) {
            zip.putNextEntry(new ZipEntry("agent.json"));
            zip.write(workbench.skillJson(agent).getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
            zip.putNextEntry(new ZipEntry("SKILL.md"));
            zip.write(workbench.skillMd(agent).getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
    }

    @PostMapping("/import")
    public Map<String, Object> importSkill(@RequestBody Map<String, String> body, HttpServletRequest request) {
        requireAdmin(request);
        String name = body.getOrDefault("name", "").strip();
        if (name.isEmpty() || repo.findByName(name) != null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "invalid or existing name: " + name);
        }
        String id = repo.create(name, body.getOrDefault("kind", "CUSTOM"),
                body.getOrDefault("sysPrompt", ""), body.getOrDefault("tools", "kb_search"),
                body.get("spaceId"), String.valueOf(request.getAttribute("username")));
        workbench.register(repo.find(id));
        return repo.find(id);
    }

    private void requireAdmin(HttpServletRequest request) {
        if (!"ADMIN".equals(String.valueOf(request.getAttribute("role")))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "system ADMIN required");
        }
    }
}
