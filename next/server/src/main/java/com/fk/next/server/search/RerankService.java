package com.fk.next.server.search;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fk.next.server.admin.ConfigService;
import com.fk.next.server.port.AgentPort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 重排服务(M1 表本地重排的三档实现,2.x WP4 吸收):
 *   none    :不重排(基线,评测 A/B 对照用)
 *   llm     :当前配置 LLM listwise 单调用重排(零工件兜底档)
 *   endpoint:内网自托管重排服务(TEI/Xinference/vLLM 承载 bge-reranker-v2-m3 或 Qwen3-Reranker 质量档),
 *            标准协议 POST {model?,query,documents} → {results:[{index,relevance_score}]};
 *            私有化语义下"本地重排"=内网自托管,产品侧只对接协议。
 * 进程内 ONNX 未采纳的决策记录:bge-reranker-v2-m3 无官方 onnx 工件,sentencepiece 分词器
 * 工程量大;自托管由运维标准组件承载(计划文档"质量档"即此形态)。
 * 门禁纪律:重排非单调有益——EvalService 在 metrics 快照 rerank_provider/embedding_on,
 * 评测页 with/without 跑分对比决定开关(核查结论 §2 警示)。失败一律降级原序,不阻塞检索。
 */
@Service
public class RerankService {

    private static final Logger log = LoggerFactory.getLogger(RerankService.class);
    private static final int MAX_INPUT = 10;

    private final ConfigService config;
    /** ObjectProvider 懒取打破装配环(rerank → agentPort → … → agentic → rerank) */
    private final ObjectProvider<AgentPort> agentPortProvider;
    private final ObjectMapper json = new ObjectMapper();
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    public RerankService(ConfigService config, ObjectProvider<AgentPort> agentPortProvider) {
        this.config = config;
        this.agentPortProvider = agentPortProvider;
    }

    public String provider() {
        String p = config.get("rerank.provider");
        return p.isEmpty() ? "none" : p;
    }

    public List<SearchService.Hit> rerank(String query, List<SearchService.Hit> hits) {
        if (hits.size() < 2) return hits;
        return switch (provider()) {
            case "llm" -> rerankLlm(query, hits);
            case "endpoint" -> rerankEndpoint(query, hits);
            default -> hits;
        };
    }

    /** endpoint 档:TEI/vLLM 标准 /rerank 协议 */
    private List<SearchService.Hit> rerankEndpoint(String query, List<SearchService.Hit> hits) {
        String url = config.get("rerank.url");
        if (url.isBlank()) return hits;
        try {
            int n = Math.min(hits.size(), MAX_INPUT);
            List<String> docs = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                docs.add(hits.get(i).pageTitle() + "\n" + hits.get(i).snippet());
            }
            Map<String, Object> body = new LinkedHashMap<>();
            String model = config.get("rerank.model");
            if (!model.isBlank()) body.put("model", model);
            body.put("query", query);
            body.put("documents", docs);
            HttpResponse<String> resp = http.send(HttpRequest.newBuilder()
                            .uri(URI.create(url))
                            .header("Content-Type", "application/json")
                            .timeout(Duration.ofSeconds(10))
                            .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)))
                            .build(),
                    HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() != 200) {
                log.warn("[rerank] endpoint HTTP {}, keep order", resp.statusCode());
                return hits;
            }
            JsonNode results = json.readTree(resp.body()).path("results");
            List<SearchService.Hit> sorted = new ArrayList<>();
            for (JsonNode r : results) {
                int idx = r.path("index").asInt(-1);
                if (idx >= 0 && idx < n) sorted.add(hits.get(idx));
            }
            for (SearchService.Hit h : hits) if (!sorted.contains(h)) sorted.add(h);
            return sorted;
        } catch (Exception e) {
            log.warn("[rerank] endpoint failed, keep order: {}", e.getMessage());
            return hits;
        }
    }

    /** llm 档:listwise 单调用排序 */
    private List<SearchService.Hit> rerankLlm(String query, List<SearchService.Hit> hits) {
        try {
            StringBuilder sb = new StringBuilder("查询:").append(query).append("\n候选(编号从 0):\n");
            int n = Math.min(hits.size(), MAX_INPUT);
            for (int i = 0; i < n; i++) {
                sb.append(i).append(". [").append(hits.get(i).pageTitle()).append("] ")
                  .append(hits.get(i).snippet()).append('\n');
            }
            sb.append("只输出 JSON:{\"order\":[按相关性从高到低的编号]}");
            String out = agentPortProvider.getObject().runBlocking("work-rerank-" + System.nanoTime(), sb.toString());
            JsonNode order = json.readTree(cleanJson(out)).path("order");
            List<SearchService.Hit> sorted = new ArrayList<>();
            for (JsonNode idx : order) {
                int i = idx.asInt(-1);
                if (i >= 0 && i < n) sorted.add(hits.get(i));
            }
            for (SearchService.Hit h : hits) if (!sorted.contains(h)) sorted.add(h);
            return sorted;
        } catch (Exception e) {
            log.warn("[rerank] llm rerank failed, keep original order", e);
            return hits;
        }
    }

    private String cleanJson(String s) {
        String t = s == null ? "" : s.strip();
        if (t.startsWith("```")) t = t.replaceFirst("^```[a-zA-Z]*\\s*", "").replaceFirst("\\s*```$", "");
        int from = t.indexOf('{'), to = t.lastIndexOf('}');
        return from >= 0 && to > from ? t.substring(from, to + 1) : t;
    }
}
