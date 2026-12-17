package com.fk.next.server.qa;

import com.fk.next.server.admin.ConfigService;
import com.fk.next.server.port.AgentPort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

/**
 * F2 上下文压缩(M2-G,spike 产品化约束:"AgentStateStore 只作恢复优化层,不作 source of truth"):
 *
 * 问题:框架会话态无界累积(spike 实锤 F2,VERSION 同行增长)。
 * 方案:产品侧轮转——会话问答超过 context.max-turns(默认 12)时:
 *   1. 用 worker agent 把旧轮次压成 ≤200 字摘要(fk_session_summary,gen+1);
 *   2. 框架 sessionId 轮转为 base#g{gen}(旧状态自然冷却,LRU/清理回收);
 *   3. 新轮提问前缀注入摘要([上下文摘要]…[当前问题]…),对话连续性由产品表承载(C2)。
 */
@Service
public class SessionCompressor {

    private static final Logger log = LoggerFactory.getLogger(SessionCompressor.class);

    private final JdbcTemplate jdbc;
    private final QaSessionRepository history;
    private final ConfigService config;
    private final AgentPort agentPort;

    public SessionCompressor(JdbcTemplate jdbc, QaSessionRepository history,
                             ConfigService config, AgentPort agentPort) {
        this.jdbc = jdbc;
        this.history = history;
        this.config = config;
        this.agentPort = agentPort;
    }

    private int maxTurns() {
        try {
            String v = config.get("context.max-turns");
            return v.isEmpty() ? 12 : Integer.parseInt(v);
        } catch (NumberFormatException e) {
            return 12;
        }
    }

    /** 当前轮转代对应的框架会话 id(状态探测用,无副作用) */
    public String effectiveSessionId(String baseSessionId) {
        int gen = currentGen(baseSessionId);
        return gen == 0 ? baseSessionId : baseSessionId + "#g" + gen;
    }

    public record SessionRef(String frameworkSessionId, String contextPrefix) {}

    /** 计算本次提问应使用的框架会话 id 与上下文前缀(必要时触发压缩) */
    public SessionRef resolve(String baseSessionId, String question) {
        int gen = currentGen(baseSessionId);
        int max = maxTurns();
        List<Map<String, Object>> rows = history.recentBySession(baseSessionId, max * 2 + 4);
        if (rows.size() > max * 2) {
            gen = compress(baseSessionId, gen, rows);
        }
        String prefix = "";
        if (gen > 0) {
            prefix = latestSummary(baseSessionId, gen)
                    .map(s -> "[上下文摘要] " + s + "\n[当前问题] ")
                    .orElse("");
        }
        return new SessionRef(gen == 0 ? baseSessionId : baseSessionId + "#g" + gen, prefix);
    }

    /** 把除最近 max 轮之外的历史压成摘要,gen+1 */
    private int compress(String baseSessionId, int gen, List<Map<String, Object>> rowsDesc) {
        int max = maxTurns();
        // rowsDesc 为倒序;取尾部(较旧)除最近 max 轮外的部分
        int keep = Math.min(max, rowsDesc.size());
        StringBuilder dialog = new StringBuilder();
        for (int i = rowsDesc.size() - 1; i >= keep; i--) {
            Map<String, Object> r = rowsDesc.get(i);
            dialog.append("问:").append(r.get("question")).append('\n')
                  .append("答:").append(abbrev(String.valueOf(r.get("answer")))).append('\n');
        }
        String summary;
        try {
            summary = agentPort.runBlocking("work-summary-" + System.nanoTime(),
                    "把以下对话压缩为不超过200字的中文摘要,保留关键事实与决定:\n" + dialog);
        } catch (Exception e) {
            log.warn("[compress] summary failed, fallback truncate", e);
            summary = dialog.substring(0, Math.min(dialog.length(), 200));
        }
        int newGen = gen + 1;
        jdbc.update("INSERT INTO fk_session_summary (session_id, gen, summary) VALUES (?,?,?)",
                baseSessionId, newGen, summary.length() > 2000 ? summary.substring(0, 2000) : summary);
        log.info("[compress] session {} rotated to gen {} ({} old turns summarized)",
                baseSessionId, newGen, rowsDesc.size() - keep);
        return newGen;
    }

    private int currentGen(String baseSessionId) {
        Integer gen = jdbc.queryForObject(
                "SELECT COALESCE(MAX(gen),0) FROM fk_session_summary WHERE session_id = ?",
                Integer.class, baseSessionId);
        return gen == null ? 0 : gen;
    }

    private java.util.Optional<String> latestSummary(String baseSessionId, int gen) {
        List<String> rows = jdbc.queryForList(
                "SELECT summary FROM fk_session_summary WHERE session_id = ? AND gen = ?",
                String.class, baseSessionId, gen);
        return rows.isEmpty() ? java.util.Optional.empty() : java.util.Optional.of(rows.get(0));
    }

    private String abbrev(String s) {
        return s == null ? "" : (s.length() > 300 ? s.substring(0, 300) + "…" : s);
    }
}
