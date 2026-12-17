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
    private final org.springframework.jdbc.core.JdbcTemplate jdbc;

    public OpsController(LlmTraceService trace, org.springframework.jdbc.core.JdbcTemplate jdbc) {
        this.trace = trace;
        this.jdbc = jdbc;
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

    /**
     * 贡献榜(M2-C 贡献激励):编写(创建页)/审核(转正)/驳回/背书 四维度计数 + 加权分
     * (背书×3 > 转正×2 = 创建×2 > 驳回×1——背书是最稀缺动作)。AI(created_by='ai')单列。
     */
    @GetMapping("/contrib")
    public List<Map<String, Object>> contrib(HttpServletRequest request) {
        requireAdmin(request);
        return jdbc.queryForList("""
                SELECT actor, SUM(created) AS created, SUM(published) AS published,
                       SUM(rejected) AS rejected, SUM(verified) AS verified,
                       SUM(created) * 2 + SUM(published) * 2 + SUM(rejected) + SUM(verified) * 3 AS score
                FROM (
                  SELECT created_by AS actor, COUNT(*) AS created, 0 AS published, 0 AS rejected, 0 AS verified
                    FROM fk_page WHERE created_by IS NOT NULL GROUP BY created_by
                  UNION ALL
                  SELECT actor, 0, COUNT(*), 0, 0 FROM fk_review_log
                    WHERE action LIKE 'PUBLISH%' AND actor IS NOT NULL GROUP BY actor
                  UNION ALL
                  SELECT actor, 0, 0, COUNT(*), 0 FROM fk_review_log
                    WHERE action = 'REJECT' AND actor IS NOT NULL GROUP BY actor
                  UNION ALL
                  SELECT verified_by, 0, 0, 0, COUNT(*) FROM fk_page
                    WHERE verified_by IS NOT NULL GROUP BY verified_by
                ) t
                GROUP BY actor ORDER BY score DESC LIMIT 20""");
    }
}
