package com.fk.next.server.search;

import com.fk.next.server.page.PageRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 块级混合检索(M1-D,2.x 保留基因:向量+关键词双路召回 RRF 融合;权限过滤内嵌两路留空间/ACL 落地后)。
 *
 * 向量路:fk_block.embed_vec(OpenAI 兼容 embedding,未配置时整路关闭降级纯关键词);
 * 关键词路:中文二字 gram 覆盖率(与 KbSearchTool 过渡方案同源,检索单元升级为块);
 * 融合:RRF(score = Σ 1/(60+rank))。
 *
 * 内存索引:启动加载 + reindexPage 增量更新;千级页面×百级块规模假设内足够,
 * 换 Lucene HNSW/pgvector 是替换本类内部实现(2.x 可插拔向量存储基因)。
 */
@Service
public class SearchService implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(SearchService.class);
    private static final int RRF_K = 60;
    private static final double KEYWORD_COVERAGE = 0.5;

    private final BlockRepository blocks;
    private final PageRepository pages;
    private final EmbeddingClient embeddings;
    private final com.fk.next.server.kg.GraphRecallService graphRecall;
    private final RerankService rerank;

    /** blockId → 向量(仅 embedding 启用时非空) */
    private final Map<String, float[]> vecIndex = new ConcurrentHashMap<>();
    /** blockId → 块行(含 content,关键词路用) */
    private final Map<String, BlockRepository.BlockRow> metaIndex = new ConcurrentHashMap<>();

    public SearchService(BlockRepository blocks, PageRepository pages, EmbeddingClient embeddings,
                         com.fk.next.server.kg.GraphRecallService graphRecall, RerankService rerank) {
        this.blocks = blocks;
        this.pages = pages;
        this.embeddings = embeddings;
        this.graphRecall = graphRecall;
        this.rerank = rerank;
    }

    @Override
    public void run(ApplicationArguments args) {
        reload();
    }

    /** 全量重载内存索引(启动/手动 reindex 端点用) */
    public synchronized void reload() {
        vecIndex.clear();
        metaIndex.clear();
        for (BlockRepository.BlockRow row : blocks.listAll()) {
            metaIndex.put(row.id(), row);
            float[] v = EmbeddingClient.deserialize(row.embedVec());
            if (v != null) vecIndex.put(row.id(), v);
        }
        log.info("[search] index reloaded: {} blocks, {} vectors, embedding={}",
                metaIndex.size(), vecIndex.size(), embeddings.enabled() ? "on" : "off");
    }

    /** 页面块重建(转正/内容变更挂钩):删旧块 → 拆分 → 向量化 → 落库 → 增量更新内存 */
    public synchronized int reindexPage(PageRepository.Page page) {
        blocks.deleteByPage(page.id());
        metaIndex.entrySet().removeIf(e -> e.getValue().pageId().equals(page.id()));
        vecIndex.keySet().removeIf(id -> !metaIndex.containsKey(id));

        List<BlockSplitter.Block> split = BlockSplitter.split(page.contentMd());
        if (split.isEmpty()) return 0;
        List<float[]> vecs = List.of();
        if (embeddings.enabled()) {
            try {
                vecs = embeddings.embed(split.stream().map(BlockSplitter.Block::contentMd).toList());
            } catch (Exception e) {
                log.warn("[search] embedding failed for page {}, fallback keyword-only", page.id(), e);
            }
        }
        for (int i = 0; i < split.size(); i++) {
            BlockSplitter.Block b = split.get(i);
            float[] v = i < vecs.size() ? vecs.get(i) : null;
            String id = blocks.insert(page.id(), page.spaceId(), b.ord(), b.kind(), b.contentMd(),
                    v == null ? null : EmbeddingClient.serialize(v));
            BlockRepository.BlockRow row =
                    new BlockRepository.BlockRow(id, page.id(), page.spaceId(), b.ord(), b.kind(), b.contentMd(), null);
            metaIndex.put(id, row);
            if (v != null) vecIndex.put(id, v);
        }
        return split.size();
    }

    public synchronized void dropPage(String pageId) {
        blocks.deleteByPage(pageId);
        metaIndex.entrySet().removeIf(e -> e.getValue().pageId().equals(pageId));
        vecIndex.keySet().removeIf(id -> !metaIndex.containsKey(id));
    }

    public boolean embeddingOn() {
        return embeddings.enabled() && !vecIndex.isEmpty();
    }

    public record Hit(String blockId, String pageId, String pageTitle, String kind,
                      String snippet, double score) {}

    /** 混合检索:向量路 + 关键词路 → RRF 融合;spaceId 过滤(权限内嵌检索分支的起步形态) */
    public List<Hit> search(String query, int topK, String spaceId) {
        String q = query == null ? "" : query.strip();
        String space = spaceId == null || spaceId.isBlank() ? "default" : spaceId;
        if (q.isEmpty() || metaIndex.isEmpty()) return List.of();

        Map<String, Double> rrf = new HashMap<>();
        // 向量路(空间过滤)
        if (embeddings.enabled() && !vecIndex.isEmpty()) {
            try {
                float[] qv = embeddings.embedOne(q);
                List<Map.Entry<String, Double>> vsim = new ArrayList<>();
                for (Map.Entry<String, float[]> e : vecIndex.entrySet()) {
                    BlockRepository.BlockRow row = metaIndex.get(e.getKey());
                    if (row == null || !space.equals(row.spaceId())) continue;
                    double c = EmbeddingClient.cosine(qv, e.getValue());
                    if (c > 0.15) vsim.add(Map.entry(e.getKey(), c));
                }
                vsim.sort(Map.Entry.<String, Double>comparingByValue().reversed());
                int rank = 0;
                for (Map.Entry<String, Double> e : vsim) {
                    rrf.merge(e.getKey(), 1.0 / (RRF_K + ++rank), Double::sum);
                }
            } catch (Exception e) {
                log.warn("[search] query embedding failed, keyword-only this round", e);
            }
        }
        // 关键词路(二字 gram 覆盖率)
        List<String> grams = TextSimilarity.grams(q);
        if (!grams.isEmpty()) {
            int need = Math.max(1, (int) Math.ceil(grams.size() * KEYWORD_COVERAGE));
            List<Map.Entry<String, Double>> ksim = new ArrayList<>();
            for (Map.Entry<String, BlockRepository.BlockRow> e : metaIndex.entrySet()) {
                if (!space.equals(e.getValue().spaceId())) continue;
                String content = e.getValue().contentMd();
                int hits = 0;
                for (String g : grams) if (content.contains(g)) hits++;
                if (hits >= need) ksim.add(Map.entry(e.getKey(), (double) hits / grams.size()));
            }
            ksim.sort(Map.Entry.<String, Double>comparingByValue().reversed());
            int rank = 0;
            for (Map.Entry<String, Double> e : ksim) {
                rrf.merge(e.getKey(), 1.0 / (RRF_K + ++rank), Double::sum);
            }
        }
        // 图谱路(M1-K):实体链接 → 1-2 跳邻边证据块进统一融合
        try {
            List<String> gblocks = graphRecall.recallBlockIds(space, q);
            int rank = 0;
            for (String bid : gblocks) {
                if (metaIndex.containsKey(bid)) {
                    rrf.merge(bid, 1.0 / (RRF_K + ++rank), Double::sum);
                }
            }
        } catch (Exception e) {
            log.warn("[search] graph recall failed, skip graph path", e);
        }
        Map<String, String> titles = pageTitles();
        List<Hit> out = new ArrayList<>();
        for (Map.Entry<String, Double> e : rrf.entrySet()) {
            BlockRepository.BlockRow row = metaIndex.get(e.getKey());
            if (row == null) continue;
            out.add(new Hit(row.id(), row.pageId(), titles.getOrDefault(row.pageId(), "(已删除)"),
                    row.kind(), snippet(row.contentMd(), q), e.getValue()));
        }
        out.sort(Comparator.comparingDouble(Hit::score).reversed());
        List<Hit> top = out.size() > topK ? out.subList(0, topK) : out;
        return rerank.rerank(q, new ArrayList<>(top)); // 重排统一出口(none/llm/endpoint 三档)
    }

    private Map<String, String> pageTitles() {
        Map<String, String> titles = new HashMap<>();
        Set<String> pageIds = new HashSet<>();
        metaIndex.values().forEach(r -> pageIds.add(r.pageId()));
        for (String pid : pageIds) {
            pages.findById(pid).ifPresent(p -> titles.put(pid, p.title()));
        }
        return titles;
    }

    private String snippet(String content, String q) {
        int at = content.indexOf(q);
        if (at < 0) {
            for (String g : TextSimilarity.grams(q)) {
                at = content.indexOf(g);
                if (at >= 0) break;
            }
        }
        if (at < 0) at = 0;
        int from = Math.max(0, at - 60);
        int to = Math.min(content.length(), at + 140);
        return (from > 0 ? "…" : "") + content.substring(from, to).replace("\n", " ")
                + (to < content.length() ? "…" : "");
    }
}
