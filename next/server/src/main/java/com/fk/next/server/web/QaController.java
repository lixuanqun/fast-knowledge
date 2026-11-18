package com.fk.next.server.web;

import com.fk.next.server.port.AgentPort;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Sinks;

import java.util.Map;

/**
 * M0 问答入口：SSE 流式（事件模型与 AG-UI 对齐，前端消费同一套语义）。
 *
 * /api/qa/ask          流式问答（sessionId 由客户端生成/携带）
 * /api/qa/confirm/{id} HITL 裁决
 * /api/qa/session/{id} 会话运行态探测（断点恢复）
 */
@RestController
@RequestMapping("/api/qa")
public class QaController {

    private final AgentPort agentPort;

    public QaController(AgentPort agentPort) {
        this.agentPort = agentPort;
    }

    @PostMapping(value = "/ask", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<String> ask(@RequestBody Map<String, String> body) {
        String sessionId = body.getOrDefault("sessionId", "default");
        String question = body.getOrDefault("q", "");

        Sinks.Many<String> sink = Sinks.many().unicast().onBackpressureBuffer();
        AgentPort.RunHandle handle = agentPort.ask(sessionId, question, event -> {
            String payload = render(event);
            if (payload != null) {
                sink.tryEmitNext(payload);
            }
            if (event.type() == AgentPort.AgentStreamEvent.Type.RUN_FINISHED
                    || event.type() == AgentPort.AgentStreamEvent.Type.RUN_ERROR) {
                sink.tryEmitComplete();
            }
        });
        // 客户端断开即取消（M0 简化：SSE 取消传播由容器层处理）
        return sink.asFlux();
    }

    @PostMapping("/confirm/{confirmId}")
    public Map<String, Object> confirm(@PathVariable String confirmId,
                                       @RequestBody Map<String, String> body) {
        String sessionId = body.getOrDefault("sessionId", "default");
        boolean approved = Boolean.parseBoolean(body.getOrDefault("approved", "false"));
        agentPort.resumeConfirm(sessionId, confirmId, approved);
        return Map.of("ok", true, "confirmId", confirmId, "approved", approved);
    }

    @GetMapping("/session/{sessionId}")
    public Map<String, Object> session(@PathVariable String sessionId) {
        return Map.of("sessionId", sessionId, "hasState", agentPort.hasSessionState(sessionId));
    }

    /** 事件 → SSE 行（JSON 化，字段与 AgentStreamEvent 对齐） */
    private String render(AgentPort.AgentStreamEvent ev) {
        return switch (ev.type()) {
            case RUN_STARTED -> event("run_started", ev.runId(), null);
            case TEXT_DELTA -> ev.delta();
            case TEXT_DONE -> "\n[RESULT] " + ev.text();
            case CONFIRM_REQUIRED -> event("confirm_required", ev.runId(), ev.confirm() != null
                    ? Map.of("confirmId", ev.confirm().confirmId(), "tool", ev.confirm().toolName())
                    : null);
            case RUN_FINISHED -> event("run_finished", ev.runId(), null);
            case RUN_ERROR -> "ERROR: " + ev.text();
            default -> null; // TOOL_* M1 接入
        };
    }

    private String event(String type, String runId, Object data) {
        String json = data == null ? "" : ",\"data\":" + data;
        return "{\"type\":\"" + type + "\",\"runId\":\"" + runId + "\"" + json + "}";
    }
}
