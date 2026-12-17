package com.fk.next.server.admin;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;

/**
 * 运维可观测端点(M1-L):GET /api/ops/llm-usage(按场景聚合)/ llm-traces(最近明细)/ quota 状态。
 * 系统 ADMIN 专属;审核台/设置页用量卡片消费。
 */
@RestController
@RequestMapping("/api/ops")
public class OpsController {

    private final LlmTraceService trace;

    public OpsController(LlmTraceService trace) {
        this.trace = trace;
    }

    private void requireAdmin(HttpServletRequest request) {
        if (!"ADMIN".equals(String.valueOf(request.getAttribute("role")))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "system ADMIN required");
        }
    }

    @GetMapping("/llm-usage")
    public Map<String, Object> usage(@RequestParam(defaultValue = "30") int days, HttpServletRequest request) {
        requireAdmin(request);
        List<Map<String, Object>> byScene = trace.usageByScene(days);
        return Map.of("days", days, "monthTokens", trace.monthTokens(), "byScene", byScene);
    }

    @GetMapping("/llm-traces")
    public List<Map<String, Object>> traces(@RequestParam(defaultValue = "50") int limit,
                                            HttpServletRequest request) {
        requireAdmin(request);
        return trace.recentTraces(limit);
    }
}
