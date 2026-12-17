package com.fk.next.server.tool;

import com.fk.next.server.gap.GapRepository;
import com.fk.next.server.page.PageRepository;
import io.agentscope.core.tool.Tool;
import io.agentscope.core.tool.ToolParam;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * kb_search 产品工具(M1-A:真实关键词检索,替换 M0 桩)。
 *
 * 检索面:已发布页面(PUBLISHED)的标题+正文关键词打分;规模假设千级页面,
 * 内存线性扫描足够(M1 后续升级为向量+关键词混合检索,权限过滤内嵌两路分支)。
 *
 * 感知层职责(§4.2-1):每次检索记 fk_search_log;零命中记 fk_gap_query
 * ——缺口是"AI 自动运营"的输入信号,巡检据此自动起草候选。
 * 引用链路保持 chunk 形态:chunkId = pageId + 锚点预留(M1 块 id 细化)。
 */
@Component
public class KbSearchTool {

    private static final int TOP_K = 3;
    private static final int SNIPPET_RADIUS = 80;
    /** 二字 gram 覆盖率阈值:命中 gram 数 / 总 gram 数 达到该比例才算命中 */
    private static final double COVERAGE_THRESHOLD = 0.5;

    private final PageRepository pages;
    private final GapRepository gaps;

    public KbSearchTool(PageRepository pages, GapRepository gaps) {
        this.pages = pages;
        this.gaps = gaps;
    }

    @Tool(
            name = "kb_search",
            description = "在知识库中检索与查询相关的知识块，返回带 chunkId 与来源的文本片段。"
                    + "回答事实类问题前必须先调用本工具。",
            readOnly = true,
            concurrencySafe = true
    )
    public String kbSearch(
            @ToolParam(name = "query", description = "检索问题，例如：A 类设备的检修周期") String query
    ) {
        String q = query == null ? "" : query.strip();
        List<Hit> hits = q.isEmpty() ? List.of() : search(q);
        gaps.logSearch(null, q, hits.size());
        if (hits.isEmpty() && !q.isEmpty()) {
            gaps.recordGap(q); // 缺口信号：检索无结果 = 知识缺失候选
        }
        StringBuilder sb = new StringBuilder("{\"hits\":[");
        for (int i = 0; i < hits.size(); i++) {
            if (i > 0) sb.append(",");
            sb.append("{\"chunkId\":\"").append(json(hits.get(i).chunkId()))
              .append("\",\"source\":\"").append(json(hits.get(i).source()))
              .append("\",\"text\":\"").append(json(hits.get(i).text())).append("\"}");
        }
        return sb.append("]}").toString();
    }

    /** 关键词打分:整串命中权重最高;中文无空格,用二字gram 覆盖率兜底(混合检索前的过渡方案) */
    private List<Hit> search(String q) {
        List<String> grams = grams(q);
        int need = Math.max(1, (int) Math.ceil(grams.size() * COVERAGE_THRESHOLD));
        List<Hit> hits = new ArrayList<>();
        for (PageRepository.Page p : pages.listBySpace("default", PageRepository.STATUS_PUBLISHED)) {
            String title = p.title() == null ? "" : p.title();
            String content = p.contentMd() == null ? "" : p.contentMd();
            int titleHits = 0, contentHits = 0;
            for (String g : grams) {
                if (title.contains(g)) titleHits++;
                if (content.contains(g)) contentHits++;
            }
            int score = 0;
            if (title.contains(q)) score += 5;
            score += 3 * Math.min(countOccurrences(content, q), 3);
            score += titleHits * 3 + contentHits;
            if (score > 0 && (titleHits + contentHits) >= need) {
                hits.add(new Hit(p.id(), title, snippet(content, q, grams), score));
            }
        }
        hits.sort(Comparator.comparingInt(Hit::score).reversed());
        return hits.size() > TOP_K ? hits.subList(0, TOP_K) : hits;
    }

    /** 检索单元:空白分词(拉丁/混合)+ 中文连续段的二字 gram(滑窗) */
    private List<String> grams(String q) {
        List<String> out = new ArrayList<>();
        for (String tok : q.split("[\\s,，。.;；:：!！?？、/\\\\()（）\\-]+")) {
            String t = tok.strip();
            if (t.length() >= 2 && !t.equals(q)) out.add(t);
        }
        StringBuilder cjk = new StringBuilder();
        for (char c : q.toCharArray()) {
            if (Character.isIdeographic(c)) {
                cjk.append(c);
            } else {
                addBigrams(cjk.toString(), out);
                cjk.setLength(0);
            }
        }
        addBigrams(cjk.toString(), out);
        return out;
    }

    private void addBigrams(String run, List<String> out) {
        for (int i = 0; i + 2 <= run.length(); i++) {
            String g = run.substring(i, i + 2);
            if (!out.contains(g)) out.add(g);
        }
    }

    private int countOccurrences(String content, String needle) {
        if (needle.isEmpty()) return 0;
        int count = 0, idx = 0;
        while ((idx = content.indexOf(needle, idx)) >= 0) {
            count++;
            idx += needle.length();
        }
        return count;
    }

    private String snippet(String content, String q, List<String> tokens) {
        int at = content.indexOf(q);
        if (at < 0) {
            for (String tok : tokens) {
                at = content.indexOf(tok);
                if (at >= 0) break;
            }
        }
        if (at < 0) {
            return content.length() > SNIPPET_RADIUS * 2 ? content.substring(0, SNIPPET_RADIUS * 2) : content;
        }
        int from = Math.max(0, at - SNIPPET_RADIUS);
        int to = Math.min(content.length(), at + SNIPPET_RADIUS);
        return (from > 0 ? "…" : "") + content.substring(from, to).replace("\n", " ") + (to < content.length() ? "…" : "");
    }

    private String json(String s) {
        return s == null ? "" : s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ");
    }

    private record Hit(String chunkId, String source, String text, int score) {}
}
