package com.fk.next.server.kg;

import com.fk.next.server.search.BlockRepository;
import com.fk.next.server.search.SearchService;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 图增强召回(M1-K,2.x WP7 吸收):问题 → 实体链接 → 1-2 跳邻边 → 邻边证据块进入召回池,
 * 与向量/关键词路在 SearchService 内 RRF 融合(多跳问题命中,如"A 部门的哪份制度规定了 B 设备的检修周期")。
 */
@Service
public class GraphRecallService {

    private static final int MAX_HOPS = 2;
    private static final int MAX_BLOCKS = 6;

    private final KgRepository kg;
    private final BlockRepository blocks;

    public GraphRecallService(KgRepository kg, BlockRepository blocks) {
        this.kg = kg;
        this.blocks = blocks;
    }

    /** 返回图路径召回的块 id(有序,近端优先) */
    public List<String> recallBlockIds(String spaceId, String question) {
        List<Map<String, Object>> linked = kg.linkEntities(spaceId, question);
        if (linked.isEmpty()) return List.of();
        Map<String, Integer> blockRank = new LinkedHashMap<>();
        for (Map<String, Object> ent : linked) {
            String entityId = String.valueOf(ent.get("id"));
            expand(entityId, 1, blockRank);
        }
        List<String> out = new ArrayList<>(blockRank.keySet());
        return out.size() > MAX_BLOCKS ? out.subList(0, MAX_BLOCKS) : out;
    }

    private void expand(String entityId, int hop, Map<String, Integer> blockRank) {
        if (hop > MAX_HOPS) return;
        for (Map<String, Object> edge : kg.neighborEdges(entityId, hop)) {
            Object evidence = edge.get("evidence_block_id");
            if (evidence != null) blockRank.putIfAbsent(String.valueOf(evidence), hop);
            // 2 跳:沿另一端实体再扩一层
            if (hop < MAX_HOPS) {
                String other = entityId.equals(String.valueOf(edge.get("src_entity_id")))
                        ? String.valueOf(edge.get("dst_entity_id"))
                        : String.valueOf(edge.get("src_entity_id"));
                expand(other, hop + 1, blockRank);
            }
        }
    }

    /** 块 id → SearchService.Hit(图谱路命中,snippet 用块内容) */
    public List<SearchService.Hit> toHits(List<String> blockIds) {
        List<SearchService.Hit> hits = new ArrayList<>();
        for (String blockId : blockIds) {
            blocks.listAll().stream()
                    .filter(b -> b.id().equals(blockId))
                    .findFirst()
                    .ifPresent(b -> hits.add(new SearchService.Hit(b.id(), b.pageId(), "", b.kind(),
                            b.contentMd().length() > 200 ? b.contentMd().substring(0, 200) : b.contentMd(), 0.0)));
        }
        return hits;
    }
}
