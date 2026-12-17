package com.fk.next.server.eval;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;

/**
 * 评测端点(M1-G,系统 ADMIN 或空间 WRITE 以上可跑;门禁用途):
 *   GET  /api/evals/datasets                数据集列表
 *   POST /api/evals/datasets                创建 {name, spaceId, topK}
 *   GET  /api/evals/datasets/{id}/cases     用例列表
 *   POST /api/evals/datasets/{id}/cases     加用例 {question, expectedPageIds, expectedKeywords}
 *   POST /api/evals/cases/{id}/enabled      启停 {enabled}
 *   DELETE /api/evals/cases/{id}            删用例
 *   POST /api/evals/datasets/{id}/runs      触发 {withJudge}
 *   GET  /api/evals/runs/{id}               run + items + metrics
 *   GET  /api/evals/datasets/{id}/runs      最近 20 次 run
 */
@RestController
@RequestMapping("/api/evals")
public class EvalController {

    private final EvalRepository repo;
    private final EvalService service;
    private final com.fk.next.server.space.SpaceService spaces;

    public EvalController(EvalRepository repo, EvalService service,
                          com.fk.next.server.space.SpaceService spaces) {
        this.repo = repo;
        this.service = service;
        this.spaces = spaces;
    }

    @GetMapping("/datasets")
    public List<Map<String, Object>> datasets() {
        return repo.listDatasets();
    }

    @PostMapping("/datasets")
    public Map<String, Object> createDataset(@RequestBody Map<String, Object> body, HttpServletRequest request) {
        String spaceId = String.valueOf(body.getOrDefault("spaceId", "default"));
        spaces.requireWrite(spaceId, spaces.actor(request));
        String name = String.valueOf(body.getOrDefault("name", "")).strip();
        if (name.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "name is required");
        int topK = body.get("topK") == null ? 5 : ((Number) body.get("topK")).intValue();
        String id = repo.createDataset(name, spaceId, topK);
        return repo.dataset(id);
    }

    @GetMapping("/datasets/{id}/cases")
    public List<Map<String, Object>> cases(@PathVariable String id) {
        return repo.listCases(id);
    }

    @PostMapping("/datasets/{id}/cases")
    public Map<String, Object> createCase(@PathVariable String id, @RequestBody Map<String, String> body,
                                          HttpServletRequest request) {
        Map<String, Object> ds = repo.dataset(id);
        if (ds == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "dataset not found");
        spaces.requireWrite(String.valueOf(ds.get("space_id")), spaces.actor(request));
        String q = body.getOrDefault("question", "").strip();
        if (q.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "question is required");
        String caseId = repo.createCase(id, q, body.get("expectedPageIds"), body.get("expectedKeywords"));
        return Map.of("ok", true, "caseId", caseId);
    }

    @PostMapping("/cases/{id}/enabled")
    public Map<String, Object> setEnabled(@PathVariable String id, @RequestBody Map<String, Object> body) {
        boolean enabled = Boolean.parseBoolean(String.valueOf(body.getOrDefault("enabled", "true")));
        return Map.of("ok", repo.setCaseEnabled(id, enabled) > 0);
    }

    @org.springframework.web.bind.annotation.DeleteMapping("/cases/{id}")
    public Map<String, Object> deleteCase(@PathVariable String id) {
        return Map.of("ok", repo.deleteCase(id) > 0);
    }

    @PostMapping("/datasets/{id}/runs")
    public Map<String, Object> startRun(@PathVariable String id, @RequestBody(required = false) Map<String, Object> body,
                                        HttpServletRequest request) {
        Map<String, Object> ds = repo.dataset(id);
        if (ds == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "dataset not found");
        spaces.requireWrite(String.valueOf(ds.get("space_id")), spaces.actor(request));
        boolean withJudge = body != null && Boolean.parseBoolean(String.valueOf(body.getOrDefault("withJudge", "false")));
        return Map.of("runId", service.startRun(id, withJudge));
    }

    @GetMapping("/runs/{id}")
    public Map<String, Object> run(@PathVariable String id) {
        Map<String, Object> run = repo.run(id);
        if (run == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "run not found");
        return Map.of("run", run, "items", repo.itemsOf(id));
    }

    @GetMapping("/datasets/{id}/runs")
    public List<Map<String, Object>> runs(@PathVariable String id) {
        return repo.runsOf(id);
    }
}
