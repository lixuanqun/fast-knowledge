package com.fk.next.server.search;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * Embedding 客户端(M1-D,LLM 中立基因的延伸:OpenAI 兼容 /embeddings)。
 * M1-F:配置改读 ConfigService(DB 覆盖 env,管理界面配置即生效);
 * 未配置 base-url 时 enabled=false,检索降级为纯关键词(纯内网可运行承诺不破)。
 */
@Component
public class EmbeddingClient {

    private static final Logger log = LoggerFactory.getLogger(EmbeddingClient.class);
    private static final int BATCH = 10;

    private final com.fk.next.server.admin.ConfigService config;
    private final com.fk.next.server.admin.LlmTraceService trace;
    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10)).build();
    private final ObjectMapper json = new ObjectMapper();

    public EmbeddingClient(com.fk.next.server.admin.ConfigService config,
                           com.fk.next.server.admin.LlmTraceService trace) {
        this.config = config;
        this.trace = trace;
    }

    public boolean enabled() {
        return !config.get(com.fk.next.server.admin.ConfigService.K_EMB_URL).isEmpty()
                && !config.get(com.fk.next.server.admin.ConfigService.K_EMB_KEY).isEmpty();
    }

    /** 批量向量化;失败抛异常由调用方决定降级 */
    public List<float[]> embed(List<String> texts) {
        List<float[]> out = new ArrayList<>();
        for (int i = 0; i < texts.size(); i += BATCH) {
            out.addAll(embedBatch(texts.subList(i, Math.min(texts.size(), i + BATCH))));
        }
        return out;
    }

    public float[] embedOne(String text) {
        return embedBatch(List.of(text)).get(0);
    }

    private List<float[]> embedBatch(List<String> batch) {
        String baseUrl = config.get(com.fk.next.server.admin.ConfigService.K_EMB_URL);
        String apiKey = config.get(com.fk.next.server.admin.ConfigService.K_EMB_KEY);
        String model = config.get(com.fk.next.server.admin.ConfigService.K_EMB_MODEL);
        long t0 = System.currentTimeMillis();
        int charsIn = batch.stream().mapToInt(String::length).sum();
        try {
            String body = json.writeValueAsString(java.util.Map.of("model", model, "input", batch));
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(baseUrl.replaceAll("/+$", "") + "/embeddings"))
                    .header("Authorization", "Bearer " + apiKey)
                    .header("Content-Type", "application/json")
                    .timeout(Duration.ofSeconds(30))
                    .POST(HttpRequest.BodyPublishers.ofString(body))
                    .build();
            HttpResponse<String> resp = http.send(req, HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() != 200) {
                throw new IllegalStateException("embeddings HTTP " + resp.statusCode() + ": "
                        + resp.body().substring(0, Math.min(resp.body().length(), 200)));
            }
            JsonNode data = json.readTree(resp.body()).path("data");
            List<float[]> vecs = new ArrayList<>();
            for (JsonNode d : data) {
                JsonNode emb = d.path("embedding");
                float[] v = new float[emb.size()];
                for (int i = 0; i < v.length; i++) v[i] = (float) emb.get(i).asDouble();
                vecs.add(v);
            }
            if (vecs.size() != batch.size()) {
                throw new IllegalStateException("embedding count mismatch: " + vecs.size() + "/" + batch.size());
            }
            trace.record("embed", model, System.currentTimeMillis() - t0, charsIn / 2, 0, null);
            return vecs;
        } catch (Exception e) {
            log.error("embedding call failed ({} texts)", batch.size(), e);
            throw new IllegalStateException("embedding failed: " + e.getMessage(), e);
        }
    }

    public static String serialize(float[] v) {
        StringBuilder sb = new StringBuilder(v.length * 9);
        for (int i = 0; i < v.length; i++) {
            if (i > 0) sb.append(',');
            sb.append(v[i]);
        }
        return sb.toString();
    }

    public static float[] deserialize(String s) {
        if (s == null || s.isEmpty()) return null;
        String[] parts = s.split(",");
        float[] v = new float[parts.length];
        for (int i = 0; i < parts.length; i++) v[i] = Float.parseFloat(parts[i]);
        return v;
    }

    public static double cosine(float[] a, float[] b) {
        if (a == null || b == null || a.length != b.length) return 0.0;
        double dot = 0, na = 0, nb = 0;
        for (int i = 0; i < a.length; i++) {
            dot += a[i] * b[i];
            na += a[i] * a[i];
            nb += b[i] * b[i];
        }
        return na == 0 || nb == 0 ? 0.0 : dot / (Math.sqrt(na) * Math.sqrt(nb));
    }
}
