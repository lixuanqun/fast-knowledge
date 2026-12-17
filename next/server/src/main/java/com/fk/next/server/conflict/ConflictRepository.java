package com.fk.next.server.conflict;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.util.List;

/**
 * 冲突候选仓储(fk_conflict,M2-B)。
 * 感知:新页转正时与既有已发布页的内容相似度超阈 → OPEN 候选;
 * 裁决:REPLACE(旧页 SUPERSEDED)/ COEXIST / DISMISS,留 decided_by 审计。
 */
@Repository
public class ConflictRepository {

    public static final String STATUS_OPEN = "OPEN";
    public static final String STATUS_REPLACED = "REPLACED";
    public static final String STATUS_COEXIST = "COEXIST";
    public static final String STATUS_DISMISSED = "DISMISSED";

    private final JdbcTemplate jdbc;

    private static final RowMapper<Conflict> MAPPER = (rs, i) -> new Conflict(
            rs.getLong("id"),
            rs.getString("new_page_id"),
            rs.getString("old_page_id"),
            rs.getDouble("similarity"),
            rs.getString("status"),
            rs.getString("decided_by"),
            rs.getTimestamp("decided_at"));

    public record Conflict(long id, String newPageId, String oldPageId, double similarity,
                           String status, String decidedBy, java.sql.Timestamp decidedAt) {}

    public ConflictRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void record(String newPageId, String oldPageId, double similarity) {
        jdbc.update("INSERT INTO fk_conflict (new_page_id, old_page_id, similarity) VALUES (?,?,?)",
                newPageId, oldPageId, similarity);
    }

    public List<Conflict> listOpen(int limit) {
        return jdbc.query("SELECT * FROM fk_conflict WHERE status = ? ORDER BY similarity DESC LIMIT ?",
                MAPPER, STATUS_OPEN, limit);
    }

    public java.util.Optional<Conflict> findById(long id) {
        return jdbc.query("SELECT * FROM fk_conflict WHERE id = ?", MAPPER, id).stream().findFirst();
    }

    public int decide(long id, String status, String actor) {
        return jdbc.update("""
                UPDATE fk_conflict SET status = ?, decided_by = ?, decided_at = CURRENT_TIMESTAMP
                WHERE id = ? AND status = ?""",
                status, actor, id, STATUS_OPEN);
    }

    public int countOpen() {
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM fk_conflict WHERE status = ?",
                Integer.class, STATUS_OPEN);
        return n == null ? 0 : n;
    }

    /** 全量导出用 */
    public List<java.util.Map<String, Object>> listAll() {
        return jdbc.queryForList("SELECT * FROM fk_conflict ORDER BY id");
    }
}
