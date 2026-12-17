package com.fk.next.server.search;

import com.fk.next.server.admin.ConfigService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 语义缓存(M1-H,2.x WP4 吸收):重复/近义问句命中直接返回缓存答案,热查询 <1ms。
 *   键:space + query;命中判定:embedding 余弦 ≥ 阈值(默认 0.95),embedding 关闭时退化为
 *   归一化全等;TTL 默认 3600s;LRU 上限 500 条。
 * 配置键:cache.enabled / cache.threshold / cache.ttl-seconds(管理界面可覆盖)。
 */
@Component
public class SemanticCache {

    private static final Logger log = LoggerFactory.getLogger(SemanticCache.class);
    private static final int MAX_ENTRIES = 500;

    private final ConfigService config;
    private final EmbeddingClient embeddings;

    private record Entry(String spaceId, float[] vec, String normQuery, String answer, long expiresAt) {}

    private final Map<String, Entry> store = new LinkedHashMap<>(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Entry> eldest) {
            return size() > MAX_ENTRIES;
        }
    };

    public SemanticCache(ConfigService config, EmbeddingClient embeddings) {
        this.config = config;
        this.embeddings = embeddings;
    }

    private boolean enabled() {
        return !"false".equalsIgnoreCase(config.get("cache.enabled"));
    }

    private double threshold() {
        try {
            return Double.parseDouble(config.get("cache.threshold").isEmpty()
                    ? "0.95" : config.get("cache.threshold"));
        } catch (NumberFormatException e) {
            return 0.95;
        }
    }

    private long ttlMs() {
        try {
            return Long.parseLong(config.get("cache.ttl-seconds").isEmpty()
                    ? "3600" : config.get("cache.ttl-seconds")) * 1000L;
        } catch (NumberFormatException e) {
            return 3_600_000L;
        }
    }

    public String get(String spaceId, String query) {
        if (!enabled()) return null;
        String nq = normalize(query);
        float[] qv = embedQuiet(query);
        synchronized (store) {
            for (Entry e : store.values()) {
                if (!e.spaceId().equals(spaceId) || e.expiresAt() < System.currentTimeMillis()) continue;
                boolean hit = qv != null && e.vec() != null
                        ? EmbeddingClient.cosine(qv, e.vec()) >= threshold()
                        : e.normQuery().equals(nq);
                if (hit) {
                    log.debug("[cache] hit for query: {}", query);
                    return e.answer();
                }
            }
        }
        return null;
    }

    public void put(String spaceId, String query, String answer) {
        if (!enabled() || answer == null || answer.isBlank()) return;
        String key = spaceId + "|" + normalize(query);
        float[] v = embedQuiet(query);
        synchronized (store) {
            store.put(key, new Entry(spaceId, v, normalize(query), answer,
                    System.currentTimeMillis() + ttlMs()));
        }
    }

    private float[] embedQuiet(String query) {
        if (!embeddings.enabled()) return null;
        try {
            return embeddings.embedOne(query);
        } catch (Exception e) {
            return null;
        }
    }

    private String normalize(String q) {
        return q == null ? "" : q.strip().replaceAll("[\\s?!。？!]+$", "").toLowerCase();
    }
}
