package com.fk.next.server.search;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fk.next.server.admin.ConfigService;
import com.fk.next.server.port.AgentPort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * 重排服务(M1-H,2.x WP4 吸收的 LLM 中立形态):
 *   provider=none(默认):不重排;provider=llm:用当前配置 LLM 单调用列表wise 排序。
 *   (本地 ONNX bge-reranker 需模型文件分发,留 D9/交付批次;LLM 重排零额外工件)
 * 门禁纪律:重排非单调有益——评测页对比 with/without 跑分决定开关(核查结论 §2 警示)。
 */
@Service
public class RerankService {

    private static final Logger log = LoggerFactory.getLogger(RerankService.class);
    private static final int MAX_INPUT = 10;

    private final ConfigService config;
    /** ObjectProvider 懒取打破装配环(rerank → agentPort → … → agentic → rerank) */
    private final org.springframework.beans.factory.ObjectProvider<AgentPort> agentPortProvider;
    private final ObjectMapper json = new ObjectMapper();

    public RerankService(ConfigService config,
                         org.springframework.beans.factory.ObjectProvider<AgentPort> agentPortProvider) {
        this.config = config;
        this.agentPortProvider = agentPortProvider;
    }

    public List<SearchService.Hit> rerank(String query, List<SearchService.Hit> hits) {
        if (hits.size() < 2 || !"llm".equalsIgnoreCase(config.get("rerank.provider"))) return hits;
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
