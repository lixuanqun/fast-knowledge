package com.fk.next.server.review;

import com.fk.next.server.conflict.ConflictRepository;
import com.fk.next.server.conflict.ConflictService;
import com.fk.next.server.gap.GapInspectionService;
import com.fk.next.server.search.SearchService;
import com.fk.next.server.gap.GapRepository;
import com.fk.next.server.page.PageRepository;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 审核转正(M0.5,搬 2.x WikiService publish/reject 语义,扩三态):
 *   POST /api/pages/{id}/publish  DRAFT → PUBLISHED(version+1),服务端比对 ai_draft_md 判定 AS_IS/EDITED
 *   POST /api/pages/{id}/reject   DRAFT → REJECTED(保留记录,进采纳率分母)
 *   GET  /api/review/stats        起草数/转正/驳回/采纳率/待处理缺口(§4.2-2 观测)
 *   GET  /api/review/gaps         OPEN 缺口列表(M1-A 感知层)
 *   POST /api/review/inspect      立即巡检:缺口 → AI 自动起草(§4.2-1 执行层)
 *
 * actor 取 JwtAuthFilter 落的 username attribute;鉴权由 /api/** filter 承担,
 * 角色门槛(仅 ADMIN 可审)留 M1 与权限模型一起做。
 */
@RestController
public class ReviewController {

    private final PageRepository pages;
    private final ReviewLogRepository reviewLog;
    private final GapRepository gaps;
    private final GapInspectionService inspection;
    private final ConflictRepository conflicts;
    private final ConflictService conflictService;
    private final SearchService searchService;
    private final com.fk.next.server.space.SpaceService spaces;
    private final com.fk.next.server.kg.KgExtractService kgExtract;
    private final org.springframework.jdbc.core.JdbcTemplate pagesJdbc;

    public ReviewController(PageRepository pages, ReviewLogRepository reviewLog,
                            GapRepository gaps, GapInspectionService inspection,
                            ConflictRepository conflicts, ConflictService conflictService,
                            SearchService searchService, com.fk.next.server.space.SpaceService spaces,
                            com.fk.next.server.kg.KgExtractService kgExtract,
                            org.springframework.jdbc.core.JdbcTemplate pagesJdbc) {
        this.pages = pages;
        this.reviewLog = reviewLog;
        this.gaps = gaps;
        this.inspection = inspection;
        this.conflicts = conflicts;
        this.conflictService = conflictService;
        this.searchService = searchService;
        this.spaces = spaces;
        this.kgExtract = kgExtract;
        this.pagesJdbc = pagesJdbc;
    }

    @PostMapping("/api/pages/{id}/publish")
    public ResponseEntity<?> publish(@PathVariable String id, HttpServletRequest request) {
        return pages.findById(id)
                .map(p -> {
                    spaces.requireWrite(p.spaceId(), spaces.actor(request)); // M1-E ACL
                    if (!PageRepository.STATUS_DRAFT.equals(p.status())) {
                        return ResponseEntity.status(HttpStatus.CONFLICT)
                                .body(Map.of("error", "only DRAFT can be published, current=" + p.status()));
                    }
                    String action;
                    if (!p.aiGenerated()) {
                        action = ReviewLogRepository.PUBLISH_MANUAL;
                    } else {
                        // 采纳判定:当前正文与 AI 原始快照一致 = 原样转正,否则 = 编辑后转正
                        action = Objects.equals(p.contentMd(), pages.findAiDraft(id))
                                ? ReviewLogRepository.PUBLISH_AS_IS
                                : ReviewLogRepository.PUBLISH_EDITED;
                    }
                    pages.publish(id);
                    reviewLog.log(id, action, actor(request));
                    PageRepository.Page published = pages.findById(id).orElseThrow();
                    conflictService.detectOnPublish(published); // M2-B 冲突感知挂钩
                    searchService.reindexPage(published);       // M1-D 块索引挂钩(转正即入检索池)
                    kgExtractThread(published);                 // M1-K 图谱抽取挂钩(异步)
                    return ResponseEntity.ok(published);
                })
                .orElse(ResponseEntity.notFound().build());
    }

    /** M1-K 抽取挂钩:异步跑,不阻塞转正响应(LLM 调用数十秒级) */
    private void kgExtractThread(PageRepository.Page page) {
        Thread t = new Thread(() -> kgExtract.extractPage(page), "kg-extract-" + page.id());
        t.setDaemon(true);
        t.start();
    }

    @PostMapping("/api/pages/{id}/reject")
    public ResponseEntity<?> reject(@PathVariable String id, HttpServletRequest request) {
        return pages.findById(id)
                .map(p -> {
                    spaces.requireWrite(p.spaceId(), spaces.actor(request)); // M1-E ACL
                    if (!PageRepository.STATUS_DRAFT.equals(p.status())) {
                        return ResponseEntity.status(HttpStatus.CONFLICT)
                                .body(Map.of("error", "only DRAFT can be rejected, current=" + p.status()));
                    }
                    pages.reject(id);
                    reviewLog.log(id, ReviewLogRepository.REJECT, actor(request));
                    return ResponseEntity.ok(pages.findById(id).orElseThrow());
                })
                .orElse(ResponseEntity.notFound().build());
    }

    @GetMapping("/api/review/stats")
    public Map<String, Object> stats(@RequestParam(defaultValue = "default") String spaceId,
                                     HttpServletRequest request) {
        spaces.requireRead(spaceId, spaces.actor(request));
        return statsFor(spaceId);
    }

    /** 统计内核(导出等内部调用共用;鉴权由入口端点负责) */
    public Map<String, Object> statsFor(String spaceId) {
        Map<String, Integer> counts = reviewLog.actionCounts();
        int asIs = counts.getOrDefault(ReviewLogRepository.PUBLISH_AS_IS, 0);
        int edited = counts.getOrDefault(ReviewLogRepository.PUBLISH_EDITED, 0);
        int manual = counts.getOrDefault(ReviewLogRepository.PUBLISH_MANUAL, 0);
        int rejected = counts.getOrDefault(ReviewLogRepository.REJECT, 0);
        int drafts = pages.countAiDrafts(spaceId);
        int adopted = asIs + edited;
        double adoptionRate = drafts == 0 ? 0.0 : (double) adopted / drafts;

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("aiDrafts", drafts);
        out.put("publishedAsIs", asIs);
        out.put("publishedEdited", edited);
        out.put("publishedManual", manual);
        out.put("rejected", rejected);
        out.put("pending", Math.max(drafts - adopted - rejected, 0));
        out.put("openGaps", gaps.countOpen());
        out.put("openConflicts", conflicts.countOpen());
        // M2-C 健康度活跃度:近 7 天页面更新数 + 问答数(运营健康指标)
        Integer activePages = pagesJdbc.queryForObject(
                "SELECT COUNT(*) FROM fk_page WHERE space_id = ? AND updated_at >= DATEADD('DAY', -7, CURRENT_TIMESTAMP)",
                Integer.class, spaceId);
        Integer activeQa = pagesJdbc.queryForObject(
                "SELECT COUNT(*) FROM fk_qa_session WHERE created_at >= DATEADD('DAY', -7, CURRENT_TIMESTAMP)",
                Integer.class);
        out.put("activity7d", (activePages == null ? 0 : activePages) + (activeQa == null ? 0 : activeQa));
        out.put("verifyCoverage", Math.round(pages.verifyCoverage(spaceId) * 10) / 10.0); // §8.1 质量护栏
        out.put("adoptionRate", Math.round(adoptionRate * 1000) / 10.0); // 百分比,1 位小数
        return out;
    }

    @GetMapping("/api/review/gaps")
    public List<GapRepository.Gap> gaps(@RequestParam(defaultValue = "20") int limit,
                                        HttpServletRequest request) {
        spaces.requireRead("default", spaces.actor(request));
        return gaps.listByStatus(GapRepository.STATUS_OPEN, Math.min(Math.max(limit, 1), 100));
    }

    @PostMapping("/api/review/inspect")
    public GapInspectionService.InspectResult inspect(HttpServletRequest request) {
        spaces.requireWrite("default", spaces.actor(request));
        return inspection.inspect();
    }

    @PostMapping("/api/review/gaps/{id}/ignore")
    public Map<String, Object> ignoreGap(@PathVariable long id) {
        gaps.markIgnored(id);
        return Map.of("ok", true, "gapId", id);
    }

    private String actor(HttpServletRequest request) {
        Object username = request.getAttribute("username");
        return username == null ? "unknown" : String.valueOf(username);
    }
}
