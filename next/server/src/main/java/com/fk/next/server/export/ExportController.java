package com.fk.next.server.export;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fk.next.server.conflict.ConflictRepository;
import com.fk.next.server.gap.GapRepository;
import com.fk.next.server.ingest.FileRepository;
import com.fk.next.server.page.PageRepository;
import com.fk.next.server.qa.QaSessionRepository;
import com.fk.next.server.review.ReviewController;
import com.fk.next.server.review.ReviewLogRepository;
import com.fk.next.server.verify.VerifyLogRepository;
import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * 全量数据导出（M1-C，战略指令 §4.2-4：数据可导出是一等功能，不是附加项）。
 *
 * 背景：政企采购制度敌视锁定（招标范本禁指定品牌、审查数据可迁移性）；
 * "沉淀=粘性"对内是留存事实，对外必须包装成开放导出才卖得动。
 *
 * GET /api/export/all.zip 产物结构（格式说明见 docs/next/数据导出说明.md）：
 *   manifest.json            导出元信息 + 页面索引（id/标题/状态/版本/AI标记/源文件/时间）
 *   pages/{id}-{slug}.md     页面全文（markdown source of truth，含 DRAFT/REJECTED 全状态）
 *   files/{id}-{slug}.txt    导入文档解析产物（溯源链：草稿 → 源文件）
 *   logs/review_log.csv      审核留痕（转正/驳回/actor/时间）
 *   logs/gaps.csv            知识缺口全状态
 *   logs/qa_sessions.csv     问答历史（审计面）
 *   stats.json               采纳率/缺口统计快照
 *
 * 无新增依赖（java.util.zip）；流式写出，不在内存拼全量。
 */
@RestController
@RequestMapping("/api/export")
public class ExportController {

    private final PageRepository pages;
    private final FileRepository files;
    private final ReviewLogRepository reviewLog;
    private final GapRepository gaps;
    private final QaSessionRepository qaSessions;
    private final ReviewController review;
    private final VerifyLogRepository verifyLog;
    private final ConflictRepository conflicts;
    private final com.fk.next.server.admin.LlmTraceService llmTrace;
    private final ObjectMapper json = new ObjectMapper();

    public ExportController(PageRepository pages, FileRepository files, ReviewLogRepository reviewLog,
                            GapRepository gaps, QaSessionRepository qaSessions, ReviewController review,
                            VerifyLogRepository verifyLog, ConflictRepository conflicts,
                            com.fk.next.server.admin.LlmTraceService llmTrace) {
        this.pages = pages;
        this.files = files;
        this.reviewLog = reviewLog;
        this.gaps = gaps;
        this.qaSessions = qaSessions;
        this.review = review;
        this.verifyLog = verifyLog;
        this.conflicts = conflicts;
        this.llmTrace = llmTrace;
    }

    @GetMapping("/all.zip")
    public void exportAll(@RequestParam(defaultValue = "default") String spaceId,
                          HttpServletResponse response) throws IOException {
        response.setContentType("application/zip");
        response.setHeader(HttpHeaders.CONTENT_DISPOSITION,
                "attachment; filename=\"kive-export-" + Instant.now().toString().substring(0, 10) + ".zip\"");

        List<PageRepository.Page> pageList = pages.listBySpace(spaceId, null);
        List<Map<String, Object>> fileList = files.listAll();
        List<Map<String, Object>> reviewRows = reviewLog.listAll();
        List<GapRepository.Gap> gapList = gaps.listAll(100_000);
        List<Map<String, Object>> qaRows = qaSessions.listAll(100_000);
        List<Map<String, Object>> verifyRows = verifyLog.listAll();
        List<Map<String, Object>> conflictRows = conflicts.listAll();
        List<Map<String, Object>> traceRows = llmTrace.recentTraces(100_000);

        try (ZipOutputStream zip = new ZipOutputStream(response.getOutputStream(), StandardCharsets.UTF_8)) {
            putText(zip, "manifest.json", json.writerWithDefaultPrettyPrinter()
                    .writeValueAsString(manifest(pageList, fileList, reviewRows, gapList, qaRows, verifyRows, conflictRows)));
            for (PageRepository.Page p : pageList) {
                putText(zip, "pages/" + p.id() + "-" + slug(p.title()) + ".md",
                        p.contentMd() == null ? "" : p.contentMd());
            }
            for (Map<String, Object> f : fileList) {
                Object text = f.get("parsed_text");
                putText(zip, "files/" + f.get("id") + "-" + slug(String.valueOf(f.get("name"))) + ".txt",
                        text == null ? "" : String.valueOf(text));
            }
            putText(zip, "logs/review_log.csv", csv(reviewRows,
                    new String[]{"id", "page_id", "action", "actor", "created_at"}));
            putText(zip, "logs/gaps.csv", csv(gapRows(gapList),
                    new String[]{"id", "query", "occurrences", "status", "draft_page_id", "updated_at"}));
            putText(zip, "logs/qa_sessions.csv", csv(qaRows,
                    new String[]{"id", "session_id", "question", "answer", "created_at"}));
            putText(zip, "logs/verify_log.csv", csv(verifyRows,
                    new String[]{"id", "page_id", "verdict", "confidence", "reasons", "auto_action", "created_at"}));
            putText(zip, "logs/conflicts.csv", csv(conflictRows,
                    new String[]{"id", "new_page_id", "old_page_id", "similarity", "status", "decided_by", "decided_at"}));
            putText(zip, "logs/llm_trace.csv", csv(traceRows,
                    new String[]{"id", "scene", "model", "latency_ms", "tokens_in", "tokens_out", "cost_est", "created_at"}));
            putText(zip, "stats.json", json.writerWithDefaultPrettyPrinter()
                    .writeValueAsString(review.statsFor(spaceId)));
        }
    }

    private Map<String, Object> manifest(List<PageRepository.Page> pageList, List<Map<String, Object>> fileList,
                                         List<Map<String, Object>> reviewRows, List<GapRepository.Gap> gapList,
                                         List<Map<String, Object>> qaRows, List<Map<String, Object>> verifyRows,
                                         List<Map<String, Object>> conflictRows) {
        List<Map<String, Object>> pageIndex = new ArrayList<>();
        for (PageRepository.Page p : pageList) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", p.id());
            m.put("title", p.title());
            m.put("status", p.status());
            m.put("version", p.version());
            m.put("aiGenerated", p.aiGenerated());
            m.put("sourceSummary", p.sourceSummary());
            m.put("verifiedBy", p.verifiedBy());
            m.put("verifiedAt", p.verifiedAt() == null ? null : String.valueOf(p.verifiedAt()));
            m.put("verifyDueAt", p.verifyDueAt() == null ? null : String.valueOf(p.verifyDueAt()));
            m.put("verifyBadge", p.verifyBadge());
            m.put("supersededBy", p.supersededBy());
            m.put("createdAt", String.valueOf(p.createdAt()));
            m.put("updatedAt", String.valueOf(p.updatedAt()));
            m.put("file", "pages/" + p.id() + "-" + slug(p.title()) + ".md");
            pageIndex.add(m);
        }
        Map<String, Object> manifest = new LinkedHashMap<>();
        manifest.put("product", "Kive (Fast Knowledge 3.0)");
        manifest.put("exportedAt", Instant.now().toString());
        manifest.put("formatVersion", 1);
        manifest.put("counts", Map.of(
                "pages", pageList.size(),
                "files", fileList.size(),
                "reviewLog", reviewRows.size(),
                "gaps", gapList.size(),
                "qaSessions", qaRows.size(),
                "verifyLog", verifyRows.size(),
                "conflicts", conflictRows.size()));
        manifest.put("pages", pageIndex);
        return manifest;
    }

    private List<Map<String, Object>> gapRows(List<GapRepository.Gap> gapList) {
        List<Map<String, Object>> rows = new ArrayList<>();
        for (GapRepository.Gap g : gapList) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", g.id());
            m.put("query", g.query());
            m.put("occurrences", g.occurrences());
            m.put("status", g.status());
            m.put("draft_page_id", g.draftPageId());
            m.put("updated_at", String.valueOf(g.updatedAt()));
            rows.add(m);
        }
        return rows;
    }

    private String csv(List<Map<String, Object>> rows, String[] cols) {
        StringBuilder sb = new StringBuilder(String.join(",", cols)).append('\n');
        for (Map<String, Object> row : rows) {
            for (int i = 0; i < cols.length; i++) {
                if (i > 0) sb.append(',');
                sb.append(escape(row.get(cols[i])));
            }
            sb.append('\n');
        }
        return sb.toString();
    }

    private String escape(Object v) {
        String s = v == null ? "" : String.valueOf(v);
        if (s.contains(",") || s.contains("\"") || s.contains("\n")) {
            return "\"" + s.replace("\"", "\"\"") + "\"";
        }
        return s;
    }

    /** 文件名安全化：去路径与非法字符，限长（id 前缀保唯一） */
    private String slug(String title) {
        String s = title == null ? "untitled" : title.replaceAll("[\\\\/:*?\"<>|\\r\\n]", "_").strip();
        if (s.isEmpty()) s = "untitled";
        return s.length() > 60 ? s.substring(0, 60) : s;
    }

    private void putText(ZipOutputStream zip, String name, String content) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(content.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }
}
