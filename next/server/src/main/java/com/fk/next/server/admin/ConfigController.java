package com.fk.next.server.admin;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 模型配置管理端点(M1-F,M0 表"模型配置:管理界面配置、连通性测试、外连管控"):
 *   GET  /api/config            当前配置(api-key 掩码)+ external-allowed
 *   POST /api/config            保存覆盖值(系统 ADMIN;外连管控在保存面强制)
 *   POST /api/config/llm/test   连通性测试(用提交参数直连 /chat/completions,不保存)
 *   POST /api/config/embed/test 连通性测试(/embeddings)
 */
@RestController
@RequestMapping("/api/config")
public class ConfigController {

    private final ConfigService config;
    private final ObjectMapper json = new ObjectMapper();
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build();

    public ConfigController(ConfigService config) {
        this.config = config;
    }

    @GetMapping
    public Map<String, Object> current(HttpServletRequest request) {
        requireAdmin(request);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("llmBaseUrl", config.get(ConfigService.K_LLM_URL));
        out.put("llmApiKeyMasked", ConfigService.mask(config.get(ConfigService.K_LLM_KEY)));
        out.put("llmApiKeySet", !config.get(ConfigService.K_LLM_KEY).isEmpty());
        out.put("llmModel", config.get(ConfigService.K_LLM_MODEL));
        out.put("embedBaseUrl", config.get(ConfigService.K_EMB_URL));
        out.put("embedApiKeyMasked", ConfigService.mask(config.get(ConfigService.K_EMB_KEY)));
        out.put("embedApiKeySet", !config.get(ConfigService.K_EMB_KEY).isEmpty());
        out.put("embedModel", config.get(ConfigService.K_EMB_MODEL));
        out.put("externalAllowed", config.externalAllowed());
        out.put("mcpClientEnabled", "true".equalsIgnoreCase(config.get("mcp.client.enabled")));
        out.put("mcpClientUrl", config.get("mcp.client.url"));
        out.put("rerankProvider", config.get("rerank.provider").isEmpty() ? "none" : config.get("rerank.provider"));
        out.put("rerankUrl", config.get("rerank.url"));
        out.put("rerankModel", config.get("rerank.model"));
        out.put("llmPriceIn", config.get("llm.price-in"));
        out.put("llmPriceOut", config.get("llm.price-out"));
        out.put("quotaMonthlyTokens", config.get("quota.monthly-tokens"));
        out.put("imEnabled", "true".equalsIgnoreCase(config.get("im.enabled")));
        out.put("contextMaxTurns", config.get("context.max-turns").isEmpty() ? "12" : config.get("context.max-turns"));
        out.put("vlmBaseUrl", config.get("vlm.base-url"));
        out.put("vlmApiKeyMasked", ConfigService.mask(config.get("vlm.api-key")));
        out.put("vlmApiKeySet", !config.get("vlm.api-key").isEmpty());
        out.put("vlmModel", config.get("vlm.model").isEmpty() ? "qwen-vl-max" : config.get("vlm.model"));
        out.put("connectorEnabled", "true".equalsIgnoreCase(config.get("connector.enabled")));
        out.put("connectorDir", config.get("connector.dir"));
        out.put("connectorInterval", config.get("connector.interval-minutes").isEmpty()
                ? "30" : config.get("connector.interval-minutes"));
        out.put("oidcEnabled", "true".equalsIgnoreCase(config.get("oidc.enabled")));
        out.put("oidcIssuer", config.get("oidc.issuer"));
        out.put("oidcClientId", config.get("oidc.client-id"));
        out.put("ldapEnabled", "true".equalsIgnoreCase(config.get("ldap.enabled")));
        out.put("ldapUrl", config.get("ldap.url"));
        return out;
    }

    @PostMapping
    public Map<String, Object> save(@RequestBody Map<String, String> body, HttpServletRequest request) {
        requireAdmin(request);
        Map<String, String> updates = new LinkedHashMap<>();
        mapIfPresent(body, "llmBaseUrl", ConfigService.K_LLM_URL, updates);
        mapIfPresent(body, "llmApiKey", ConfigService.K_LLM_KEY, updates);
        mapIfPresent(body, "llmModel", ConfigService.K_LLM_MODEL, updates);
        mapIfPresent(body, "embedBaseUrl", ConfigService.K_EMB_URL, updates);
        mapIfPresent(body, "embedApiKey", ConfigService.K_EMB_KEY, updates);
        mapIfPresent(body, "embedModel", ConfigService.K_EMB_MODEL, updates);
        mapIfPresent(body, "externalAllowed", ConfigService.K_EXT_ALLOWED, updates);
        mapIfPresent(body, "mcpClientEnabled", "mcp.client.enabled", updates);
        mapIfPresent(body, "mcpClientUrl", "mcp.client.url", updates);
        mapIfPresent(body, "rerankProvider", "rerank.provider", updates);
        mapIfPresent(body, "rerankUrl", "rerank.url", updates);
        mapIfPresent(body, "rerankModel", "rerank.model", updates);
        mapIfPresent(body, "llmPriceIn", "llm.price-in", updates);
        mapIfPresent(body, "llmPriceOut", "llm.price-out", updates);
        mapIfPresent(body, "quotaMonthlyTokens", "quota.monthly-tokens", updates);
        mapIfPresent(body, "imEnabled", "im.enabled", updates);
        mapIfPresent(body, "contextMaxTurns", "context.max-turns", updates);
        mapIfPresent(body, "vlmBaseUrl", "vlm.base-url", updates);
        mapIfPresent(body, "vlmApiKey", "vlm.api-key", updates);
        mapIfPresent(body, "vlmModel", "vlm.model", updates);
        mapIfPresent(body, "wecomEnabled", "wecom.enabled", updates);
        mapIfPresent(body, "wecomToken", "wecom.token", updates);
        mapIfPresent(body, "wecomAesKey", "wecom.encoding-aes-key", updates);
        mapIfPresent(body, "wecomCorpId", "wecom.corp-id", updates);
        mapIfPresent(body, "dingtalkEnabled", "dingtalk.enabled", updates);
        mapIfPresent(body, "dingtalkSecret", "dingtalk.app-secret", updates);
        mapIfPresent(body, "connectorEnabled", "connector.enabled", updates);
        mapIfPresent(body, "connectorDir", "connector.dir", updates);
        mapIfPresent(body, "connectorInterval", "connector.interval-minutes", updates);
        mapIfPresent(body, "oidcEnabled", "oidc.enabled", updates);
        mapIfPresent(body, "oidcIssuer", "oidc.issuer", updates);
        mapIfPresent(body, "oidcClientId", "oidc.client-id", updates);
        mapIfPresent(body, "oidcClientSecret", "oidc.client-secret", updates);
        mapIfPresent(body, "oidcRedirectUri", "oidc.redirect-uri", updates);
        mapIfPresent(body, "ldapEnabled", "ldap.enabled", updates);
        mapIfPresent(body, "ldapUrl", "ldap.url", updates);
        mapIfPresent(body, "ldapBindTemplate", "ldap.bind-template", updates);
        try {
            config.save(updates);
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        }
        return Map.of("ok", true, "version", config.version());
    }

    @PostMapping("/llm/test")
    public Map<String, Object> testLlm(@RequestBody Map<String, String> body, HttpServletRequest request) {
        requireAdmin(request);
        String url = body.getOrDefault("baseUrl", config.get(ConfigService.K_LLM_URL));
        String key = body.getOrDefault("apiKey", config.get(ConfigService.K_LLM_KEY));
        String model = body.getOrDefault("model", config.get(ConfigService.K_LLM_MODEL));
        if (!config.externalAllowed()) {
            requireInternal(url);
        }
        long t0 = System.currentTimeMillis();
        try {
            String reqBody = json.writeValueAsString(Map.of(
                    "model", model,
                    "messages", List.of(Map.of("role", "user", "content", "ping")),
                    "max_tokens", 8));
            HttpResponse<String> resp = post(url.replaceAll("/+$", "") + "/chat/completions", key, reqBody);
            long ms = System.currentTimeMillis() - t0;
            if (resp.statusCode() == 200) {
                JsonNode n = json.readTree(resp.body());
                String reply = n.path("choices").path(0).path("message").path("content").asText("");
                return Map.of("ok", true, "latencyMs", ms, "reply", reply.length() > 80 ? reply.substring(0, 80) : reply);
            }
            return Map.of("ok", false, "latencyMs", ms, "error",
                    "HTTP " + resp.statusCode() + ": " + resp.body().substring(0, Math.min(resp.body().length(), 200)));
        } catch (Exception e) {
            return Map.of("ok", false, "latencyMs", System.currentTimeMillis() - t0, "error", String.valueOf(e.getMessage()));
        }
    }

    @PostMapping("/embed/test")
    public Map<String, Object> testEmbed(@RequestBody Map<String, String> body, HttpServletRequest request) {
        requireAdmin(request);
        String url = body.getOrDefault("baseUrl", config.get(ConfigService.K_EMB_URL));
        String key = body.getOrDefault("apiKey", config.get(ConfigService.K_EMB_KEY));
        String model = body.getOrDefault("model", config.get(ConfigService.K_EMB_MODEL));
        if (url.isBlank() || key.isBlank()) {
            return Map.of("ok", false, "error", "embedding 未配置(base-url/api-key 为空)");
        }
        if (!config.externalAllowed()) {
            requireInternal(url);
        }
        long t0 = System.currentTimeMillis();
        try {
            String reqBody = json.writeValueAsString(Map.of("model", model, "input", List.of("连通性测试")));
            HttpResponse<String> resp = post(url.replaceAll("/+$", "") + "/embeddings", key, reqBody);
            long ms = System.currentTimeMillis() - t0;
            if (resp.statusCode() == 200) {
                int dim = json.readTree(resp.body()).path("data").path(0).path("embedding").size();
                return Map.of("ok", true, "latencyMs", ms, "dimensions", dim);
            }
            return Map.of("ok", false, "latencyMs", ms, "error",
                    "HTTP " + resp.statusCode() + ": " + resp.body().substring(0, Math.min(resp.body().length(), 200)));
        } catch (Exception e) {
            return Map.of("ok", false, "latencyMs", System.currentTimeMillis() - t0, "error", String.valueOf(e.getMessage()));
        }
    }

    private HttpResponse<String> post(String url, String key, String body) throws Exception {
        return http.send(HttpRequest.newBuilder()
                .uri(URI.create(url))
                .header("Authorization", "Bearer " + key)
                .header("Content-Type", "application/json")
                .timeout(Duration.ofSeconds(20))
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build(), HttpResponse.BodyHandlers.ofString());
    }

    private void requireInternal(String url) {
        if (!ConfigService.isInternalUrl(url)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "外连管控已关闭,不允许测试公网地址");
        }
    }

    private void requireAdmin(HttpServletRequest request) {
        if (!"ADMIN".equals(String.valueOf(request.getAttribute("role")))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "system ADMIN required");
        }
    }

    private void mapIfPresent(Map<String, String> body, String field, String key, Map<String, String> updates) {
        if (body.containsKey(field)) updates.put(key, body.get(field));
    }
}
