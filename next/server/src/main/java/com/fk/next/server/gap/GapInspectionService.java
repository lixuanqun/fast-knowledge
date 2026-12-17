package com.fk.next.server.gap;

import com.fk.next.server.draft.DraftService;
import com.fk.next.server.page.PageRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 知识缺口巡检(M1-A,战略指令 §4.2-1 反转默认态的执行层):
 *   感知:kb_search 零命中 → fk_gap_query(KbSearchTool 记)
 *   执行:巡检取 OPEN 缺口(按出现次数排序)→ AI 自动起草候选(DRAFT)→ 人只在审核台裁决
 *   触发:每小时定时 + 审核台手动「立即巡检」
 *
 * 与 2.x WP9 的区别:2.x 只给"建议列表"等人补文档;3.0 默认 AI 起草到位,人只做转正/驳回。
 */
@Service
public class GapInspectionService {

    private static final Logger log = LoggerFactory.getLogger(GapInspectionService.class);
    private static final int BATCH_LIMIT = 5;

    private final GapRepository gaps;
    private final DraftService drafts;
    private final com.fk.next.server.notify.NotificationService notifications;

    public GapInspectionService(GapRepository gaps, DraftService drafts,
                                com.fk.next.server.notify.NotificationService notifications) {
        this.gaps = gaps;
        this.drafts = drafts;
        this.notifications = notifications;
    }

    /** 每小时自动巡检(首次延迟 10 分钟,避开启动期) */
    @Scheduled(initialDelay = 600_000, fixedDelay = 3_600_000)
    public void scheduledInspect() {
        try {
            InspectResult result = inspect();
            if (!result.drafted().isEmpty()) {
                log.info("[gap-inspect] auto-drafted {} pages from knowledge gaps", result.drafted().size());
            }
        } catch (Exception e) {
            log.error("[gap-inspect] scheduled run failed", e);
        }
    }

    /** 一轮巡检:OPEN 缺口 → 自动起草;返回起草明细与跳过原因 */
    public InspectResult inspect() {
        List<GapRepository.Gap> open = gaps.listByStatus(GapRepository.STATUS_OPEN, BATCH_LIMIT);
        List<Map<String, Object>> drafted = new ArrayList<>();
        List<Map<String, Object>> skipped = new ArrayList<>();
        for (GapRepository.Gap gap : open) {
            String material = "知识缺口巡检发现:近期有 %d 次检索「%s」无命中。"
                    .formatted(gap.occurrences(), gap.query())
                    + "请起草一篇覆盖该主题的页面;素材不足处给出通用但严谨的表述并标注需人工核实。";
            PageRepository.Page page = drafts.draftBlocking(gap.query(), material);
            if (page == null) {
                skipped.add(Map.of("gapId", gap.id(), "query", gap.query(), "reason", "draft failed"));
            } else {
                gaps.markDrafted(gap.id(), page.id());
                notifications.notify("GAP_DRAFTED", "缺口「" + gap.query() + "」已自动起草候选「"
                        + page.title() + "」,待裁决");
                drafted.add(Map.of("gapId", gap.id(), "query", gap.query(),
                        "pageId", page.id(), "title", page.title()));
            }
        }
        return new InspectResult(open.size(), drafted, skipped);
    }

    public record InspectResult(int inspected, List<Map<String, Object>> drafted,
                                List<Map<String, Object>> skipped) {}
}
