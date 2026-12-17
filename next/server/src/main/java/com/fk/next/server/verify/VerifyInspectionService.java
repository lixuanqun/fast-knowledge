package com.fk.next.server.verify;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fk.next.server.page.PageRepository;
import com.fk.next.server.port.AgentPort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 验证质检巡检(M2-A,§4.2-1 反转默认态在验证环节的执行层):
 *   AI 每日自动质检已发布页(时效/完整性/未定稿痕迹)→ 留 Quality Log(置信度+理由)
 *   仅当「当前已背书 且 NEEDS_REVERIFY 且 confidence ≥ 0.8」才自动撤背书(AUTO_UNVERIFY);
 *   其余只给建议,背书/裁决永远属于人(产品理念:AI 可无限接近完成态,背书属于人)。
 *
 * 与 Guru 的区别:Guru 2026 也走向 AI 自动验证,但其前身人工验证模式已被自己证伪;
 * 我们从第一天就是 AI 默认 + 人例外,且全部质检留痕可导出(fk_verify_log 进 ZIP)。
 */
@Service
public class VerifyInspectionService {

    private static final Logger log = LoggerFactory.getLogger(VerifyInspectionService.class);
    private static final int BATCH_LIMIT = 10;
    private static final double AUTO_UNVERIFY_CONFIDENCE = 0.8;

    private final PageRepository pages;
    private final VerifyLogRepository verifyLog;
    private final AgentPort agentPort;
    private final com.fk.next.server.notify.NotificationService notifications;
    private final ObjectMapper json = new ObjectMapper();

    public VerifyInspectionService(PageRepository pages, VerifyLogRepository verifyLog, AgentPort agentPort,
                                   com.fk.next.server.notify.NotificationService notifications) {
        this.pages = pages;
        this.verifyLog = verifyLog;
        this.agentPort = agentPort;
        this.notifications = notifications;
    }

    /** 每日自动质检(首次延迟 15 分钟) */
    @Scheduled(initialDelay = 900_000, fixedDelay = 86_400_000)
    public void scheduledInspect() {
        try {
            InspectResult r = inspect();
            if (!r.autoUnverified().isEmpty()) {
                log.info("[verify-inspect] auto-unverified {} pages (high-confidence NEEDS_REVERIFY)",
                        r.autoUnverified().size());
            }
        } catch (Exception e) {
            log.error("[verify-inspect] scheduled run failed", e);
        }
    }

    /** 一轮质检:已发布页(优先验证队列:未背书/过期)→ AI 质检 → 留痕 → 高置信自动撤背书 */
    public InspectResult inspect() {
        List<PageRepository.Page> queue = pages.listVerifyQueue("default", BATCH_LIMIT);
        List<PageRepository.Page> verified = pages.listBySpace("default", PageRepository.STATUS_PUBLISHED)
                .stream().filter(p -> "VERIFIED".equals(p.verifyBadge())).limit(BATCH_LIMIT).toList();

        List<Map<String, Object>> checked = new ArrayList<>();
        List<Map<String, Object>> autoUnverified = new ArrayList<>();
        List<PageRepository.Page> targets = new ArrayList<>(verified);
        queue.stream().limit(Math.max(0, BATCH_LIMIT - verified.size())).forEach(targets::add);

        for (PageRepository.Page p : targets) {
            Verdict v = aiCheck(p);
            boolean auto = "VERIFIED".equals(p.verifyBadge())
                    && VerifyLogRepository.VERDICT_NEEDS_REVERIFY.equals(v.verdict())
                    && v.confidence() >= AUTO_UNVERIFY_CONFIDENCE;
            verifyLog.log(p.id(), v.verdict(), v.confidence(), v.reasons(),
                    auto ? VerifyLogRepository.AUTO_UNVERIFY : null);
            if (auto) {
                pages.unverify(p.id());
                notifications.notify("UNVERIFIED", "AI 质检高置信撤背书:「" + p.title() + "」("
                        + v.confidence() + ") " + v.reasons());
                autoUnverified.add(Map.of("pageId", p.id(), "title", p.title(),
                        "confidence", v.confidence(), "reasons", v.reasons()));
            } else {
                checked.add(Map.of("pageId", p.id(), "title", p.title(),
                        "verdict", v.verdict(), "confidence", v.confidence()));
            }
        }
        return new InspectResult(targets.size(), checked, autoUnverified);
    }

    /** AI 质检:runBlocking + 严格 JSON 解析;解析失败按 OK 低置信降级(不触发自动动作) */
    private Verdict aiCheck(PageRepository.Page p) {
        String verifiedInfo = p.verifiedAt() == null
                ? "从未人工背书"
                : "背书于 " + p.verifiedAt() + "(有效期至 " + p.verifyDueAt() + ")";
        String sessionId = "verify-" + p.id() + "-" + System.currentTimeMillis();
        try {
            String out = agentPort.runBlocking(sessionId,
                    VerifyPrompts.user(p.title(), p.contentMd(), verifiedInfo));
            JsonNode node = json.readTree(stripFence(out));
            String verdict = node.path("verdict").asText(VerifyLogRepository.VERDICT_OK);
            if (!VerifyLogRepository.VERDICT_NEEDS_REVERIFY.equals(verdict)) {
                verdict = VerifyLogRepository.VERDICT_OK;
            }
            double confidence = Math.min(Math.max(node.path("confidence").asDouble(0.0), 0.0), 1.0);
            StringBuilder reasons = new StringBuilder();
            for (JsonNode r : node.path("reasons")) {
                if (!reasons.isEmpty()) reasons.append("; ");
                reasons.append(r.asText());
            }
            return new Verdict(verdict, confidence, reasons.toString());
        } catch (Exception e) {
            log.warn("[verify-inspect] page {} ai check failed, degrade to OK", p.id(), e);
            return new Verdict(VerifyLogRepository.VERDICT_OK, 0.0, "质检调用失败,降级为 OK:" + e.getMessage());
        }
    }

    private String stripFence(String s) {
        String t = s == null ? "" : s.strip();
        if (t.startsWith("```")) {
            t = t.replaceFirst("^```[a-zA-Z]*\\s*", "").replaceFirst("\\s*```$", "");
        }
        int from = t.indexOf('{');
        int to = t.lastIndexOf('}');
        return from >= 0 && to > from ? t.substring(from, to + 1) : t;
    }

    public record Verdict(String verdict, double confidence, String reasons) {}

    public record InspectResult(int inspected, List<Map<String, Object>> checked,
                                List<Map<String, Object>> autoUnverified) {}
}
