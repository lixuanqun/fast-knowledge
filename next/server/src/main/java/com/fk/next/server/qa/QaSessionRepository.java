package com.fk.next.server.qa;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Map;

/**
 * C2 会话表：问答历史落自有表（产品语义状态）。
 * AgentStateStore 只是 agent 恢复优化层——审计、统计、缺口分析都从这张表来。
 */
@Repository
public class QaSessionRepository {

    private final JdbcTemplate jdbc;

    public QaSessionRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void record(String sessionId, String question, String answer, String refsJson) {
        jdbc.update("INSERT INTO fk_qa_session (session_id, question, answer, refs_json) VALUES (?,?,?,?)",
                sessionId, question, answer, refsJson);
    }

    public List<Map<String, Object>> recentBySession(String sessionId, int limit) {
        return jdbc.queryForList(
                "SELECT id, question, answer, refs_json, created_at FROM fk_qa_session "
                        + "WHERE session_id = ? ORDER BY id DESC LIMIT " + Math.min(Math.max(limit, 1), 100),
                sessionId);
    }

    /** 全量导出用（M1-C 开放导出）：按 id 升序，上限防内存爆炸 */
    public List<Map<String, Object>> listAll(int limit) {
        return jdbc.queryForList(
                "SELECT id, session_id, question, answer, refs_json, created_at FROM fk_qa_session "
                        + "ORDER BY id LIMIT " + Math.min(Math.max(limit, 1), 100_000));
    }
}
