package com.fk.next.server.search;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fk.next.server.port.AgentPort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Agentic 检索(M1-H,2.x WP6 吸收):规划 → 并行多路 → 自评充分性 → 不足重检索(限 2 轮)。
 * 过程步骤经 CitationBridge 随 refs 事件下发前端可视化(AG-UI 步骤语义)。
 *
 * LLM 调用走 "work-" 会话命名空间(worker 模板:中性系统提示、无工具、单轮);
 * 检索路复用 SearchService 混合检索;重排复用 RerankService。
 */
@Service
public class AgenticSearchService {

    private static final Logger log = LoggerFactory.getLogger(AgenticSearchService.class);
    private static final int MAX_ROUNDS = 2;
    private static final int PER_QUERY_K = 4;

    private final SearchService search;
    private final RerankService rerank;
    /** ObjectProvider 懒取打破装配环(agentic → agentPort → adapter → sessions → toolkitFactory → agentic) */
    private final org.springframework.beans.factory.ObjectProvider<AgentPort> agentPortProvider;
    private final ObjectMapper json = new ObjectMapper();

    public AgenticSearchService(SearchService search, RerankService rerank,
                                org.springframework.beans.factory.ObjectProvider<AgentPort> agentPortProvider) {
        this.search = search;
        this.rerank = rerank;
        this.agentPortProvider = agentPortProvider;
    }

    public record Result(List<SearchService.Hit> hits, List<String> steps) {}

    public Result searchAgentic(String question, String spaceId) {
        List<String> steps = new ArrayList<>();
        String sid = "work-agentic-" + System.nanoTime();
        steps.add("规划:判定问题复杂度");
        boolean complex = isComplex(sid, question);
        List<String> queries;
        if (complex) {
            queries = decompose(sid, question);
            steps.add("分解为 " + queries.size() + " 个子查询: " + String.join(" / ", queries));
        } else {
            queries = List.of(question);
            steps.add("简单问题:单路检索");
        }

        List<SearchService.Hit> hits = searchAll(queries, spaceId);
        int round = 0;
        while (!sufficient(sid, question, hits) && round < MAX_ROUNDS) {
            round++;
            queries = rewrite(sid, question, hits);
            steps.add("第 " + round + " 轮自评不足 → 重检索: " + String.join(" / ", queries));
            hits = merge(hits, searchAll(queries, spaceId));
        }
        steps.add(round == 0 ? "自评充分,结束" : "第 " + round + " 轮后结束(上限 " + MAX_ROUNDS + " 轮)");
        hits = rerank.rerank(question, hits);
        return new Result(hits.size() > 6 ? hits.subList(0, 6) : hits, steps);
    }

    private List<SearchService.Hit> searchAll(List<String> queries, String spaceId) {
        List<SearchService.Hit> merged = new ArrayList<>();
        for (String q : queries) merged = merge(merged, search.search(q, PER_QUERY_K, spaceId));
        return merged;
    }

    private List<SearchService.Hit> merge(List<SearchService.Hit> a, List<SearchService.Hit> b) {
        Map<String, SearchService.Hit> byBlock = new LinkedHashMap<>();
        for (SearchService.Hit h : a) byBlock.putIfAbsent(h.blockId(), h);
        for (SearchService.Hit h : b) byBlock.putIfAbsent(h.blockId(), h);
        return new ArrayList<>(byBlock.values());
    }

    private boolean isComplex(String sid, String question) {
        String out = llm(sid, "判断问题是否需要多步/多源检索。只输出 JSON:{\"complex\":true|false}\n问题:" + question);
        try {
            return json.readTree(cleanJson(out)).path("complex").asBoolean(false);
        } catch (Exception e) {
            return false;
        }
    }

    private List<String> decompose(String sid, String question) {
        String out = llm(sid, "把问题分解为 2-4 个可独立检索的子查询。只输出 JSON:{\"queries\":[\"...\"]}\n问题:" + question);
        return readQueries(out, question);
    }

    private List<String> rewrite(String sid, String question, List<SearchService.Hit> hits) {
        StringBuilder ctx = new StringBuilder();
        for (SearchService.Hit h : hits) ctx.append("- ").append(h.pageTitle()).append(": ").append(h.snippet()).append('\n');
        String out = llm(sid, "已有检索结果不足以回答问题。给出 2-3 个改写后的检索查询。只输出 JSON:{\"queries\":[\"...\"]}\n问题:"
                + question + "\n已有结果:\n" + ctx);
        return readQueries(out, question);
    }

    private boolean sufficient(String sid, String question, List<SearchService.Hit> hits) {
        if (hits.isEmpty()) return false;
        StringBuilder ctx = new StringBuilder();
        for (SearchService.Hit h : hits) ctx.append("- ").append(h.pageTitle()).append(": ").append(h.snippet()).append('\n');
        String out = llm(sid, "判断检索结果是否足以回答问题。只输出 JSON:{\"sufficient\":true|false}\n问题:"
                + question + "\n检索结果:\n" + ctx);
        try {
            return json.readTree(cleanJson(out)).path("sufficient").asBoolean(true);
        } catch (Exception e) {
            return true;
        }
    }

    private List<String> readQueries(String out, String fallback) {
        List<String> qs = new ArrayList<>();
        try {
            JsonNode arr = json.readTree(cleanJson(out)).path("queries");
            for (JsonNode q : arr) qs.add(q.asText());
        } catch (Exception e) {
            log.warn("[agentic] queries parse failed, fallback single query", e);
        }
        if (qs.isEmpty()) qs.add(fallback);
        return qs.size() > 4 ? qs.subList(0, 4) : qs;
    }

    private String llm(String sidBase, String prompt) {
        return agentPortProvider.getObject().runBlocking(sidBase + "-" + System.nanoTime(), prompt);
    }

    private String cleanJson(String s) {
        String t = s == null ? "" : s.strip();
        if (t.startsWith("```")) t = t.replaceFirst("^```[a-zA-Z]*\\s*", "").replaceFirst("\\s*```$", "");
        int from = t.indexOf('{'), to = t.lastIndexOf('}');
        return from >= 0 && to > from ? t.substring(from, to + 1) : t;
    }
}
