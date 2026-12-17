package com.fk.next.server.admin;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 配置服务(M1-F):DB(fk_config) 覆盖 env 默认;version 单调递增供 ModelProvider 感知变更重建模型。
 * 键:llm.base-url / llm.api-key / llm.model / embed.base-url / embed.api-key / embed.model / llm.external-allowed
 * 外连管控(2.x 基因 LLM_ALLOW_EXTERNAL):false 时仅允许回环/私网 host 的 base-url。
 */
@Service
public class ConfigService {

    public static final String K_LLM_URL = "llm.base-url";
    public static final String K_LLM_KEY = "llm.api-key";
    public static final String K_LLM_MODEL = "llm.model";
    public static final String K_EMB_URL = "embed.base-url";
    public static final String K_EMB_KEY = "embed.api-key";
    public static final String K_EMB_MODEL = "embed.model";
    public static final String K_EXT_ALLOWED = "llm.external-allowed";

    private final ConfigRepository repo;
    private final AtomicLong version = new AtomicLong();

    private final String envLlmUrl;
    private final String envLlmKey;
    private final String envLlmModel;
    private final String envEmbUrl;
    private final String envEmbKey;
    private final String envEmbModel;

    public ConfigService(ConfigRepository repo,
                         @Value("${agentscope.openai.base-url:}") String envLlmUrl,
                         @Value("${agentscope.openai.api-key:}") String envLlmKey,
                         @Value("${agentscope.openai.model-name:qwen-plus}") String envLlmModel,
                         @Value("${fk.embedding.base-url:}") String envEmbUrl,
                         @Value("${fk.embedding.api-key:}") String envEmbKey,
                         @Value("${fk.embedding.model:text-embedding-v3}") String envEmbModel) {
        this.repo = repo;
        this.envLlmUrl = envLlmUrl;
        this.envLlmKey = envLlmKey;
        this.envLlmModel = envLlmModel;
        this.envEmbUrl = envEmbUrl;
        this.envEmbKey = envEmbKey;
        this.envEmbModel = envEmbModel;
    }

    public String get(String key) {
        Map<String, String> db = repo.all();
        String v = db.get(key);
        if (v != null && !v.isEmpty()) return v;
        return switch (key) {
            case K_LLM_URL -> envLlmUrl;
            case K_LLM_KEY -> envLlmKey;
            case K_LLM_MODEL -> envLlmModel;
            case K_EMB_URL -> envEmbUrl;
            case K_EMB_KEY -> envEmbKey;
            case K_EMB_MODEL -> envEmbModel;
            case K_EXT_ALLOWED -> "true";
            default -> "";
        };
    }

    public boolean externalAllowed() {
        return "true".equalsIgnoreCase(get(K_EXT_ALLOWED));
    }

    /** 保存覆盖值并 bump 版本(模型供给方据此重建);外连管控在保存面强制 */
    public void save(Map<String, String> updates) {
        boolean ext = updates.containsKey(K_EXT_ALLOWED)
                ? "true".equalsIgnoreCase(updates.get(K_EXT_ALLOWED)) : externalAllowed();
        String url = updates.getOrDefault(K_LLM_URL, get(K_LLM_URL));
        String embUrl = updates.getOrDefault(K_EMB_URL, get(K_EMB_URL));
        if (!ext) {
            requireInternal(url, K_LLM_URL);
            requireInternal(embUrl, K_EMB_URL);
        }
        updates.forEach((k, v) -> repo.put(k, v == null ? "" : v));
        version.incrementAndGet();
    }

    /** 回环/私网判定(外连管控) */
    public static boolean isInternalUrl(String url) {
        if (url == null || url.isBlank()) return true; // 空=未启用,不算外连
        try {
            String host = java.net.URI.create(url).getHost();
            if (host == null) return false;
            if (host.equals("localhost") || host.endsWith(".local")) return true;
            if (host.matches("(?i)^[a-z0-9-]+(\\.[a-z0-9-]+)*\\.(aliyuncs\\.com|dashscope\\.cn)$")) {
                return false; // 云端域名视为外连(由 external-allowed 决定)
            }
            java.net.InetAddress addr = java.net.InetAddress.getByName(host);
            return addr.isLoopbackAddress() || addr.isSiteLocalAddress() || addr.isLinkLocalAddress();
        } catch (Exception e) {
            return false;
        }
    }

    private void requireInternal(String url, String key) {
        if (!isInternalUrl(url)) {
            throw new IllegalArgumentException(
                    "外连管控已关闭(llm.external-allowed=false)," + key + " 不允许指向公网地址: " + url);
        }
    }

    public long version() {
        return version.get();
    }

    /** 展示用掩码(管理界面回显不泄露全量密钥) */
    public static String mask(String secret) {
        if (secret == null || secret.length() <= 8) return secret == null ? "" : "****";
        return secret.substring(0, 4) + "****" + secret.substring(secret.length() - 4);
    }
}
