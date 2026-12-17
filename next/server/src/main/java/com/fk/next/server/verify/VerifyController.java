package com.fk.next.server.verify;

import com.fk.next.server.page.PageRepository;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 验证机制端点(M2-A,差异化三件套最后一件):
 *   GET  /api/review/verify-queue     已发布但未背书/背书过期的页 + 每页最新 AI 质检建议
 *   POST /api/pages/{id}/verify       人工背书(默认 180 天有效期;days 可配,0=立即过期仅测试用)
 *   POST /api/pages/{id}/unverify     撤背书(回验证队列)
 *   POST /api/review/verify-inspect   手动触发 AI 质检巡检(日常为每日定时)
 *
 * 背书是人的动作(产品理念);AI 只给建议与高置信自动撤背书(VerifyInspectionService)。
 */
@RestController
public class VerifyController {

    private static final int DEFAULT_VERIFY_DAYS = 180;

    private final PageRepository pages;
    private final VerifyLogRepository verifyLog;
    private final VerifyInspectionService inspection;
    private final com.fk.next.server.space.SpaceService spaces;

    public VerifyController(PageRepository pages, VerifyLogRepository verifyLog,
                            VerifyInspectionService inspection, com.fk.next.server.space.SpaceService spaces) {
        this.pages = pages;
        this.verifyLog = verifyLog;
        this.inspection = inspection;
        this.spaces = spaces;
    }

    @GetMapping("/api/review/verify-queue")
    public List<Map<String, Object>> queue(@RequestParam(defaultValue = "default") String spaceId,
                                           HttpServletRequest request) {
        spaces.requireRead(spaceId, spaces.actor(request));
        List<PageRepository.Page> queue = pages.listVerifyQueue(spaceId, 50);
        Map<String, VerifyLogRepository.VerifyLog> latest =
                verifyLog.latestByPage(queue.stream().map(PageRepository.Page::id).toList());
        List<Map<String, Object>> out = new ArrayList<>();
        for (PageRepository.Page p : queue) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", p.id());
            m.put("title", p.title());
            m.put("badge", p.verifyBadge());
            m.put("verifiedBy", p.verifiedBy());
            m.put("verifyDueAt", p.verifyDueAt() == null ? null : String.valueOf(p.verifyDueAt()));
            m.put("updatedAt", String.valueOf(p.updatedAt()));
            VerifyLogRepository.VerifyLog l = latest.get(p.id());
            if (l != null) {
                m.put("aiVerdict", l.verdict());
                m.put("aiConfidence", l.confidence());
                m.put("aiReasons", l.reasons());
                m.put("aiCheckedAt", String.valueOf(l.createdAt()));
            }
            out.add(m);
        }
        return out;
    }

    @PostMapping("/api/pages/{id}/verify")
    public ResponseEntity<?> verify(@PathVariable String id,
                                    @RequestParam(defaultValue = "" + DEFAULT_VERIFY_DAYS) int days,
                                    HttpServletRequest request) {
        Object username = request.getAttribute("username");
        String actor = username == null ? "unknown" : String.valueOf(username);
        return pages.findById(id)
                .map(p -> {
                    spaces.requireWrite(p.spaceId(), spaces.actor(request)); // M1-E ACL
                    Timestamp due = new Timestamp(System.currentTimeMillis() + Math.max(days, 0) * 86_400_000L);
                    pages.verify(id, actor, due);
                    return ResponseEntity.ok(pages.findById(id).orElseThrow());
                })
                .orElse(ResponseEntity.notFound().build());
    }

    @PostMapping("/api/pages/{id}/unverify")
    public ResponseEntity<?> unverify(@PathVariable String id, HttpServletRequest request) {
        return pages.findById(id)
                .map(p -> {
                    spaces.requireWrite(p.spaceId(), spaces.actor(request)); // M1-E ACL
                    pages.unverify(id);
                    return ResponseEntity.ok(pages.findById(id).orElseThrow());
                })
                .orElse(ResponseEntity.notFound().build());
    }

    @PostMapping("/api/review/verify-inspect")
    public VerifyInspectionService.InspectResult inspect(HttpServletRequest request) {
        spaces.requireWrite("default", spaces.actor(request));
        return inspection.inspect();
    }
}
