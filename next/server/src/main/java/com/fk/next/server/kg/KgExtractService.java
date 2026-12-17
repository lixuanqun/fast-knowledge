package com.fk.next.server.kg;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fk.next.server.page.PageRepository;
import com.fk.next.server.port.AgentPort;
import com.fk.next.server.search.BlockRepository;
import com.fk.next.server.search.BlockSplitter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 图谱抽取(M1-K,2.x WP7 吸收+轻本体):页面转正后异步抽取实体/关系入图。
 *   类型约束:仅 fk_kg_type 字典内的类型(路线 A 红线二:类型外置配置);
 *   grounding:抽取的实体名未匹配既有实体 → 待裁决队列(人裁 合并/新建/忽略),不自动污染图;
 *   高价值实体限制:每页至多 12 实体/8 边(LLM 成本护栏,同 2.x 预算上限纪律)。
 */
@Service
public class KgExtractService {

    private static final Logger log = LoggerFactory.getLogger(KgExtractService.class);
    private static final int MAX_ENTITIES = 12;
    private static final int MAX_EDGES = 8;

    private final KgRepository kg;
    private final BlockRepository blocks;
    private final AgentPort agentPort;
    private final ObjectMapper json = new ObjectMapper();

    public KgExtractService(KgRepository kg, BlockRepository blocks, AgentPort agentPort) {
        this.kg = kg;
        this.blocks = blocks;
        this.agentPort = agentPort;
    }

    /** 页面级抽取:逐块(限前 6 块)LLM 抽实体/关系 → 入图/入 grounding 队列 */
    public void extractPage(PageRepository.Page page) {
        try {
            List<BlockRepository.BlockRow> pageBlocks = blocks.listByPage(page.id());
            int blockNo = 0;
            for (BlockRepository.BlockRow b : pageBlocks) {
                if (blockNo++ >= 6) break;
                if (b.contentMd().length() < 20) continue;
                extractBlock(page.spaceId(), b);
            }
        } catch (Exception e) {
            log.error("[kg] extract page {} failed", page.id(), e);
        }
    }

    private void extractBlock(String spaceId, BlockRepository.BlockRow block) {
        String prompt = """
                从知识块中抽取实体与关系。实体类型限:%s;关系类型限:%s。
                只输出 JSON:{"entities":[{"name":"...","type":"...","desc":"..."}],
                "edges":[{"src":"实体名","dst":"实体名","relation":"..."}]}
                无则输出空数组。知识块:
                %s"""
                .formatted(String.join("/", kg.entityTypes()), String.join("/", kg.relationTypes()),
                        block.contentMd().length() > 3000 ? block.contentMd().substring(0, 3000) : block.contentMd());
        String out = agentPort.runBlocking("work-kg-" + System.nanoTime(), prompt);
        JsonNode root;
        try {
            String t = out.strip();
            if (t.startsWith("```")) t = t.replaceFirst("^```[a-zA-Z]*\\s*", "").replaceFirst("\\s*```$", "");
            int from = t.indexOf('{'), to = t.lastIndexOf('}');
            if (from < 0 || to <= from) return;
            root = json.readTree(t.substring(from, to + 1));
        } catch (Exception e) {
            log.warn("[kg] extract parse failed for block {}", block.id());
            return;
        }
        int entities = 0, edges = 0;
        for (JsonNode e : root.path("entities")) {
            if (entities++ >= MAX_ENTITIES) break;
            String name = e.path("name").asText("").strip();
            String type = e.path("type").asText("").strip();
            if (name.isEmpty() || !kg.entityTypes().contains(type)) continue;
            String existing = kg.findEntityByName(spaceId, name);
            if (existing != null) continue;
            if (kg.hasDecidedGrounding(spaceId, name)) continue; // 已裁决(含忽略)不重复入队
            // 未匹配 → grounding 待裁决队列(不自动入图)
            List<java.util.Map<String, Object>> open = kg.openGroundings(spaceId);
            boolean queued = open.stream().anyMatch(g -> name.equals(String.valueOf(g.get("proposed_name"))));
            if (!queued) kg.addGrounding(spaceId, name, type, block.id());
        }
        for (JsonNode e : root.path("edges")) {
            if (edges++ >= MAX_EDGES) break;
            String src = e.path("src").asText("").strip();
            String dst = e.path("dst").asText("").strip();
            String rel = e.path("relation").asText("").strip();
            if (!kg.relationTypes().contains(rel)) continue;
            String srcId = kg.findEntityByName(spaceId, src);
            String dstId = kg.findEntityByName(spaceId, dst);
            if (srcId == null || dstId == null) continue; // 端点未入图(待裁决)的边暂不建
            kg.createEdge(spaceId, srcId, dstId, rel, block.id());
        }
    }
}
