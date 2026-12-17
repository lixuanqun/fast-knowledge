package com.fk.next.server.admin;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

/**
 * LLM 用量可观测与配额护栏(M1-L,2.x WP10 吸收):
 *   trace:scene/model/延迟/token 估算/成本估算(单价配置 llm.price-in/out 每千 token 元);
 *   配额:quota.monthly-tokens(0=关闭),超限抛 QuotaExceeded,调用面(runBlocking/qa)拒绝并提示。
 * token 为估算值(字符/2,CJK 近似)——护栏用途足够,精确计费留 OTel/Langfuse 集成批次。
 */
@Service
public class LlmTraceService {

    public static class QuotaExceeded extends RuntimeException {
        public QuotaExceeded(String msg) { super(msg); }
    }

    private final JdbcTemplate jdbc;
    private final ConfigService config;

    public LlmTraceService(JdbcTemplate jdbc, ConfigService config) {
        this.jdbc = jdbc;
        this.config = config;
    }

    public static int estimateTokens(String text) {
        return text == null ? 0 : Math.max(1, text.length() / 2);
    }

    public void record(String scene, String model, long latencyMs, int tokensIn, int tokensOut, String correlationId) {
        double cost = (tokensIn / 1000.0) * priceIn() + (tokensOut / 1000.0) * priceOut();
        jdbc.update("""
                INSERT INTO fk_llm_trace (scene, model, latency_ms, tokens_in, tokens_out, cost_est, correlation_id)
                VALUES (?,?,?,?,?,?,?)""",
                scene, model, latencyMs, tokensIn, tokensOut, Math.round(cost * 1e6) / 1e6, correlationId);
    }

    /** 月度 token 配额检查(0=关闭) */
    public void checkQuota(String scene) {
        long quota = quotaMonthly();
        if (quota <= 0) return;
        long used = monthTokens();
        if (used >= quota) {
            throw new QuotaExceeded("月度 LLM 配额已用尽(" + used + "/" + quota + " tokens),场景 " + scene
                    + " 被拒绝;请在系统设置调整 quota.monthly-tokens");
        }
    }

    public long monthTokens() {
        Long n = jdbc.queryForObject(
                "SELECT COALESCE(SUM(tokens_in + tokens_out),0) FROM fk_llm_trace "
                        + "WHERE created_at >= DATE_TRUNC('MONTH', CURRENT_TIMESTAMP)", Long.class);
        return n == null ? 0 : n;
    }

    /** 按场景聚合(近 N 天):调用数/token/成本/平均延迟 */
    public List<Map<String, Object>> usageByScene(int days) {
        return jdbc.queryForList("""
                SELECT scene, COUNT(*) AS calls, SUM(tokens_in + tokens_out) AS tokens,
                       SUM(cost_est) AS cost, AVG(latency_ms) AS avg_latency_ms
                FROM fk_llm_trace WHERE created_at >= DATEADD('DAY', -?, CURRENT_TIMESTAMP)
                GROUP BY scene ORDER BY tokens DESC""", days);
    }

    public List<Map<String, Object>> recentTraces(int limit) {
        return jdbc.queryForList(
                "SELECT * FROM fk_llm_trace ORDER BY id DESC LIMIT " + Math.min(Math.max(limit, 1), 200));
    }

    private double priceIn() {
        try { return Double.parseDouble(config.get("llm.price-in").isEmpty() ? "0" : config.get("llm.price-in")); }
        catch (NumberFormatException e) { return 0; }
    }

    private double priceOut() {
        try { return Double.parseDouble(config.get("llm.price-out").isEmpty() ? "0" : config.get("llm.price-out")); }
        catch (NumberFormatException e) { return 0; }
    }

    private long quotaMonthly() {
        try { return Long.parseLong(config.get("quota.monthly-tokens").isEmpty() ? "0" : config.get("quota.monthly-tokens")); }
        catch (NumberFormatException e) { return 0; }
    }
}
