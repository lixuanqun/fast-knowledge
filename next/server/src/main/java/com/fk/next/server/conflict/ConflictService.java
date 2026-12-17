package com.fk.next.server.conflict;

import com.fk.next.server.page.PageRepository;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 冲突检测与裁决(M2-B,差异化三件套之三)。
 *
 * 感知:页面转正时,与既有已发布页做内容二字 gram Jaccard 相似度;
 *       超阈(0.30)记 OPEN 候选(每页至多 3 条,按相似度降序)。
 * 裁决(人):REPLACE = 新取代旧——旧页 SUPERSEDED(bi-temporal:取代=失效而非删除,
 *       历史版本与取代关系留在库内,可审计可导出);COEXIST = 并存;DISMISS = 误报。
 * 检索面:kb_search 只查 PUBLISHED,SUPERSEDED 自动退出召回——"知识淘汰有机制"。
 *
 * 相似度为词面级过渡方案;M1 混合检索落地后可升级为语义相似度+冲突点定位。
 */
@Service
public class ConflictService {

    private static final double THRESHOLD = 0.30;
    private static final int MAX_PER_PAGE = 3;

    private final PageRepository pages;
    private final ConflictRepository conflicts;
    private final com.fk.next.server.search.SearchService searchService;
    private final com.fk.next.server.kg.KgRepository kgRepo;
    private final com.fk.next.server.notify.NotificationService notifications;

    public ConflictService(PageRepository pages, ConflictRepository conflicts,
                           com.fk.next.server.search.SearchService searchService,
                           com.fk.next.server.kg.KgRepository kgRepo,
                           com.fk.next.server.notify.NotificationService notifications) {
        this.pages = pages;
        this.conflicts = conflicts;
        this.searchService = searchService;
        this.kgRepo = kgRepo;
        this.notifications = notifications;
    }

    /** 转正挂钩:检测新页与既有已发布页的冲突候选 */
    public int detectOnPublish(PageRepository.Page newPage) {
        String content = newPage.contentMd() == null ? "" : newPage.contentMd();
        Set<String> base = bigrams(content);
        if (base.isEmpty()) return 0;
        List<Double> sims = new ArrayList<>();
        for (PageRepository.Page o : pages.listBySpace("default", PageRepository.STATUS_PUBLISHED)) {
            if (o.id().equals(newPage.id())) continue;
            double sim = jaccard(base, bigrams(o.contentMd() == null ? "" : o.contentMd()));
            if (sim >= THRESHOLD) {
                conflicts.record(newPage.id(), o.id(), Math.round(sim * 1000) / 1000.0);
                notifications.notify("CONFLICT", "冲突候选:「" + newPage.title() + "」⇄「" + o.title()
                        + "」相似度 " + Math.round(sim * 100) + "%,待裁决");
                sims.add(sim);
            }
        }
        sims.sort(Comparator.reverseOrder());
        return Math.min(sims.size(), MAX_PER_PAGE);
    }

    /** 裁决:REPLACE / COEXIST / DISMISS */
    public ConflictRepository.Conflict resolve(long conflictId, String action, String actor) {
        ConflictRepository.Conflict c = conflicts.findById(conflictId)
                .orElseThrow(() -> new IllegalArgumentException("conflict not found: " + conflictId));
        if (!ConflictRepository.STATUS_OPEN.equals(c.status())) {
            throw new IllegalStateException("conflict already decided: " + c.status());
        }
        String status = switch (action) {
            case "REPLACE" -> {
                pages.supersede(c.oldPageId(), c.newPageId()); // 旧页失效(不删除),取代关系留痕
                searchService.dropPage(c.oldPageId());          // 被取代页退出检索召回
                kgRepo.invalidateEdgesByBlocks(kgRepo.blockIdsOfPage(c.oldPageId())); // M1-K bi-temporal 边失效
                yield ConflictRepository.STATUS_REPLACED;
            }
            case "COEXIST" -> ConflictRepository.STATUS_COEXIST;
            case "DISMISS" -> ConflictRepository.STATUS_DISMISSED;
            default -> throw new IllegalArgumentException("unknown action: " + action);
        };
        conflicts.decide(conflictId, status, actor);
        return conflicts.findById(conflictId).orElseThrow();
    }

    /** 中文/字母数字连续段的二字 gram 集合 */
    private Set<String> bigrams(String text) {
        Set<String> out = new HashSet<>();
        StringBuilder run = new StringBuilder();
        for (char c : text.toCharArray()) {
            if (Character.isLetterOrDigit(c)) {
                run.append(c);
            } else {
                addRun(run.toString(), out);
                run.setLength(0);
            }
        }
        addRun(run.toString(), out);
        return out;
    }

    private void addRun(String run, Set<String> out) {
        for (int i = 0; i + 2 <= run.length(); i++) out.add(run.substring(i, i + 2));
    }

    private double jaccard(Set<String> a, Set<String> b) {
        if (a.isEmpty() || b.isEmpty()) return 0.0;
        int inter = 0;
        Set<String> small = a.size() <= b.size() ? a : b;
        Set<String> big = a.size() <= b.size() ? b : a;
        for (String g : small) if (big.contains(g)) inter++;
        return (double) inter / (a.size() + b.size() - inter);
    }
}
