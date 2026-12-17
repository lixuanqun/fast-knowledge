package com.fk.next.server.eval;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fk.next.server.port.AgentPort;
import com.fk.next.server.search.RerankService;
import com.fk.next.server.search.SearchService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 评测执行器(M1-G,2.x WP3 吸收 + 检索/生成分段):
 *   检索段:recall@k / MRR / keyword_hit(对 SearchService 直测,无 LLM 成本)
 *   生成段(可选 withJudge):AgentPort 问答 + LLM judge 忠实度(答案是否被命中块支持)
 * 指标聚合写 fk_eval_run.metrics_json;合入门禁纪律见 ROADMAP/核查结论(指标不回退)。
 */
@Service
public class EvalService {

    private static final Logger log = LoggerFactory.getLogger(EvalService.class);

    private static final String JUDGE_SYSTEM = """
            你是 RAG 忠实度评审。给定问题、检索到的知识块与模型答案,判断答案是否被知识块支持:
            只输出 JSON:{"faithfulness":0.0到1.0,"reason":"中文一句话"}
            答案中任何无法从知识块推出的事实性陈述都扣分。""";

    private final EvalRepository repo;
    private final SearchService search;
    private final AgentPort agentPort;
    private final RerankService rerank;
    private final ObjectMapper json = new ObjectMapper();
    private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "eval-runner");
        t.setDaemon(true);
        return t;
    });

    public EvalService(EvalRepository repo, SearchService search, AgentPort agentPort, RerankService rerank) {
        this.repo = repo;
        this.search = search;
        this.agentPort = agentPort;
        this.rerank = rerank;
    }

    /** 异步跑一个 dataset;返回 runId */
    public String startRun(String datasetId, boolean withJudge) {
        Map<String, Object> ds = repo.dataset(datasetId);
        if (ds == null) throw new IllegalArgumentException("dataset not found: " + datasetId);
        String runId = repo.createRun(datasetId, withJudge);
        int topK = ((Number) ds.get("top_k") == null ? 5 : ((Number) ds.get("top_k")).intValue());
        String spaceId = String.valueOf(ds.get("space_id"));
        executor.submit(() -> runSync(runId, datasetId, spaceId, topK, withJudge));
        return runId;
    }

    private void runSync(String runId, String datasetId, String spaceId, int topK, boolean withJudge) {
        try {
            List<Map<String, Object>> cases = repo.listCases(datasetId);
            List<Double> recalls = new ArrayList<>();
            List<Double> mrrs = new ArrayList<>();
            int kwHits = 0, judged = 0;
            double faithSum = 0;
            long latencySum = 0;
            int n = 0;
            for (Map<String, Object> c : cases) {
                Object enabled = c.get("enabled");
                if (enabled != null && ((Number) enabled).intValue() == 0) continue;
                String question = String.valueOf(c.get("question"));
                List<String> expectedPages = splitList(c.get("expected_page_ids"));
                List<String> keywords = splitList(c.get("expected_keywords"));

                long t0 = System.currentTimeMillis();
                List<SearchService.Hit> hits = search.search(question, topK, spaceId);
                long latency = System.currentTimeMillis() - t0;

                List<String> hitPages = hits.stream().map(SearchService.Hit::pageId).distinct().toList();
                Integer firstRank = null;
                for (int i = 0; i < hitPages.size(); i++) {
                    if (expectedPages.contains(hitPages.get(i))) { firstRank = i + 1; break; }
                }
                double recall = expectedPages.isEmpty() ? (hits.isEmpty() ? 0 : 1)
                        : (double) hitPages.stream().filter(expectedPages::contains).count() / expectedPages.size();
                boolean kwHit = keywords.isEmpty() || hits.stream().anyMatch(h ->
                        keywords.stream().anyMatch(k -> h.snippet().contains(k) || h.pageTitle().contains(k)));

                Double faith = null;
                if (withJudge) {
                    faith = judge(question, hits);
                    if (faith != null) { faithSum += faith; judged++; }
                }
                repo.insertItem(runId, String.valueOf(c.get("id")), question, String.join(",", hitPages),
                        firstRank, recall, kwHit, faith, latency);
                recalls.add(recall);
                mrrs.add(firstRank == null ? 0.0 : 1.0 / firstRank);
                if (kwHit) kwHits++;
                latencySum += latency;
                n++;
            }
            Map<String, Object> metrics = new LinkedHashMap<>();
            metrics.put("cases", n);
            metrics.put("recall_at_k", avg(recalls));
            metrics.put("mrr", avg(mrrs));
            metrics.put("keyword_hit_rate", n == 0 ? 0 : (double) kwHits / n);
            metrics.put("avg_latency_ms", n == 0 ? 0 : (double) latencySum / n);
            if (judged > 0) metrics.put("faithfulness", Math.round(faithSum / judged * 1000) / 1000.0);
            // A/B 门禁快照(重排非单调有益:with/without 跑分对比决定开关)
            metrics.put("rerank_provider", rerank.provider());
            metrics.put("embedding_on", search.embeddingOn());
            repo.finishRun(runId, "DONE", json.writeValueAsString(metrics));
        } catch (Exception e) {
            log.error("[eval] run {} failed", runId, e);
            repo.finishRun(runId, "FAILED", "{\"error\":\"" + e.getMessage() + "\"}");
        }
    }

    /** 生成段忠实度:问答 agent 回答 vs 检索块,LLM judge */
    private Double judge(String question, List<SearchService.Hit> hits) {
        try {
            String answer = agentPort.runBlocking("eval-judge-" + System.nanoTime(), question);
            StringBuilder ctx = new StringBuilder();
            for (SearchService.Hit h : hits) ctx.append("- [").append(h.pageTitle()).append("] ").append(h.snippet()).append('\n');
            String prompt = "问题:" + question + "\n知识块:\n" + ctx + "\n模型答案:" + answer;
            String out = agentPort.runBlocking("eval-judge-" + System.nanoTime(), JUDGE_SYSTEM + "\n" + prompt);
            String cleaned = out.strip();
            int from = cleaned.indexOf('{'), to = cleaned.lastIndexOf('}');
            if (from >= 0 && to > from) cleaned = cleaned.substring(from, to + 1);
            return json.readTree(cleaned).path("faithfulness").asDouble(0.0);
        } catch (Exception e) {
            log.warn("[eval] judge failed for question: {}", question, e);
            return null;
        }
    }

    private List<String> splitList(Object v) {
        if (v == null) return List.of();
        String s = String.valueOf(v).strip();
        if (s.isEmpty()) return List.of();
        return Arrays.stream(s.split(",")).map(String::strip).filter(x -> !x.isEmpty()).toList();
    }

    private double avg(List<Double> xs) {
        if (xs.isEmpty()) return 0;
        double sum = 0;
        for (double x : xs) sum += x;
        return Math.round(sum / xs.size() * 1000) / 1000.0;
    }
}
