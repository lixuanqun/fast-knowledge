package com.fk.next.server.research;

import com.fk.next.server.page.PageRepository;
import com.fk.next.server.port.AgentPort;
import com.fk.next.server.search.AgenticSearchService;
import com.fk.next.server.search.SearchService;
import com.fk.next.server.web.SseProtocol;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Sinks;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 深度研究(M1-I,M1 表核心差异化):给定主题 2-3 轮迭代检索 → 产出带 chunk 级引用的结构化报告
 * → 一键存为页面草稿(DRAFT,人审核转正)。
 *
 * 长任务 checkpoint:Temporal 的单机等价 = fk_draft_task 任务表 + SSE 步骤流(可断线重连看任务态);
 * 引用全程携带:报告文末「## 引用来源」列块级引用(blockId/pageId/标题/snippet)。
 */
@Service
public class DeepResearchService {

    private static final Logger log = LoggerFactory.getLogger(DeepResearchService.class);
    private static final int MAX_ROUNDS = 3;
    private static final int PER_ROUND_K = 6;

    private final AgenticSearchService agentic;
    private final SearchService search;
    private final AgentPort agentPort;
    private final PageRepository pages;
    private final com.fasterxml.jackson.databind.ObjectMapper json = new com.fasterxml.jackson.databind.ObjectMapper();

    public DeepResearchService(AgenticSearchService agentic, SearchService search,
                               AgentPort agentPort, PageRepository pages) {
        this.agentic = agentic;
        this.search = search;
        this.agentPort = agentPort;
        this.pages = pages;
    }

    public Flux<String> research(String topic, String spaceId) {
        Sinks.Many<String> sink = Sinks.many().unicast().onBackpressureBuffer();
        Thread worker = new Thread(() -> {
            try {
                Set<SearchService.Hit> collected = new LinkedHashSet<>();
                List<String> steps = new ArrayList<>();

                step(sink, "第 1 轮:Agentic 检索主题");
                AgenticSearchService.Result r1 = agentic.searchAgentic(topic, spaceId);
                collected.addAll(r1.hits());
                steps.addAll(r1.steps());

                for (int round = 2; round <= MAX_ROUNDS; round++) {
                    step(sink, "第 " + round + "轮:分析缺口并补充检索");
                    List<String> followUps = gapQueries(topic, collected);
                    if (followUps.isEmpty()) {
                        steps.add("第 " + round + " 轮:无新增缺口,提前收敛");
                        break;
                    }
                    for (String fq : followUps) {
                        collected.addAll(search.search(fq, PER_ROUND_K, spaceId));
                    }
                    steps.add("第 " + round + " 轮补检: " + String.join(" / ", followUps));
                }

                step(sink, "编译报告(带引用)");
                String report = compileReport(topic, collected);
                String md = report + "\n\n## 引用来源\n" + citationsSection(collected);

                PageRepository.Page page = pages.createAiDraft(spaceId,
                        titleOf(topic), md, md, "深度研究: " + topic
                                + "(" + steps.size() + " 步, " + collected.size() + " 块引用)");
                sink.tryEmitNext(SseProtocol.event("draft_saved", null,
                        Map.of("pageId", page.id(), "title", page.title(),
                                "citations", collected.size(), "steps", steps.size())));
                sink.tryEmitComplete();
            } catch (Exception e) {
                log.error("[research] topic failed: {}", topic, e);
                sink.tryEmitNext("ERROR: 深度研究失败: " + e.getMessage());
                sink.tryEmitComplete();
            }
        }, "research-" + System.nanoTime());
        worker.setDaemon(true);
        worker.start();
        return sink.asFlux();
    }

    /** 缺口分析:基于已收集块,让 LLM 提出仍需检索的子问题(无缺口返回空) */
    private List<String> gapQueries(String topic, Set<SearchService.Hit> collected) {
        StringBuilder ctx = new StringBuilder();
        int n = 0;
        for (SearchService.Hit h : collected) {
            if (n++ >= 12) break;
            ctx.append("- [").append(h.pageTitle()).append("] ").append(h.snippet()).append('\n');
        }
        String out = agentPort.runBlocking("work-research-" + System.nanoTime(), """
                研究主题:%s
                已检索到的知识块:
                %s
                列出仍缺失、需要进一步检索的 0-3 个子问题(若已覆盖主题核心方面则输出空列表)。
                只输出 JSON:{"queries":["..."]}""".formatted(topic, ctx));
        List<String> qs = new ArrayList<>();
        try {
            String t = out.strip();
            if (t.startsWith("```")) t = t.replaceFirst("^```[a-zA-Z]*\\s*", "").replaceFirst("\\s*```$", "");
            int from = t.indexOf('{'), to = t.lastIndexOf('}');
            if (from >= 0 && to > from) t = t.substring(from, to + 1);
            for (var q : json.readTree(t).path("queries")) {
                qs.add(q.asText());
            }
        } catch (Exception e) {
            log.warn("[research] gap queries parse failed", e);
        }
        return qs.size() > 3 ? qs.subList(0, 3) : qs;
    }

    private String compileReport(String topic, Set<SearchService.Hit> collected) {
        StringBuilder ctx = new StringBuilder();
        int i = 0;
        for (SearchService.Hit h : collected) {
            ctx.append('[').append(++i).append("] [").append(h.pageTitle()).append("] ")
               .append(h.snippet()).append('\n');
        }
        return agentPort.runBlocking("work-research-" + System.nanoTime(), """
                你是研究报告撰写助手。基于编号知识块撰写主题「%s」的结构化 Markdown 报告:
                - 一级标题为「# %s(深度研究报告)」,二级标题分节
                - 关键论断句尾标注引用编号,如 [3]
                - 知识块未覆盖的方面明确写「现有知识未覆盖,建议补充」,不编造
                - 直接输出 Markdown,不要解释
                知识块:
                %s""".formatted(topic, topic, ctx));
    }

    private String citationsSection(Set<SearchService.Hit> collected) {
        StringBuilder sb = new StringBuilder();
        int i = 0;
        for (SearchService.Hit h : collected) {
            sb.append(++i).append(". [").append(h.blockId()).append("] 《").append(h.pageTitle())
              .append("》 ").append(h.snippet().length() > 80 ? h.snippet().substring(0, 80) + "…" : h.snippet())
              .append('\n');
        }
        return sb.toString();
    }

    private void step(Sinks.Many<String> sink, String text) {
        sink.tryEmitNext(SseProtocol.event("step", null, Map.of("text", text)));
    }

    private String titleOf(String topic) {
        String t = topic.strip();
        return (t.length() > 180 ? t.substring(0, 180) : t) + "(深度研究)";
    }
}
