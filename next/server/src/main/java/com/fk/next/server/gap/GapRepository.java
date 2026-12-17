package com.fk.next.server.gap;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.util.List;

/**
 * 检索日志与知识缺口仓储(M1-A)。
 * 缺口信号 = kb_search 零命中(感知层);巡检把缺口转成 AI 起草候选(§4.2-1:
 * AI 自动运营为默认,人只裁决例外)。
 */
@Repository
public class GapRepository {

    public static final String STATUS_OPEN = "OPEN";
    public static final String STATUS_DRAFTED = "DRAFTED";
    public static final String STATUS_IGNORED = "IGNORED";

    private final JdbcTemplate jdbc;

    private static final RowMapper<Gap> MAPPER = (rs, i) -> new Gap(
            rs.getLong("id"),
            rs.getString("query"),
            rs.getInt("occurrences"),
            rs.getString("status"),
            rs.getString("draft_page_id"),
            rs.getTimestamp("updated_at"));

    public record Gap(long id, String query, int occurrences, String status,
                      String draftPageId, Timestamp updatedAt) {}

    public GapRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void logSearch(String sessionId, String query, int hitCount) {
        jdbc.update("INSERT INTO fk_search_log (session_id, query, hit_count) VALUES (?,?,?)",
                sessionId, query, hitCount);
    }

    /** 零命中查询入缺口表(同 query 累加 occurrences) */
    public void recordGap(String query) {
        int updated = jdbc.update("""
                UPDATE fk_gap_query SET occurrences = occurrences + 1, updated_at = CURRENT_TIMESTAMP
                WHERE query = ? AND status = ?""", query, STATUS_OPEN);
        if (updated == 0) {
            jdbc.update("INSERT INTO fk_gap_query (query, occurrences, status) VALUES (?,?,?)",
                    query, 1, STATUS_OPEN);
        }
    }

    public List<Gap> listByStatus(String status, int limit) {
        return jdbc.query("""
                SELECT * FROM fk_gap_query WHERE status = ?
                ORDER BY occurrences DESC, updated_at DESC LIMIT ?""",
                MAPPER, status, limit);
    }

    public int countOpen() {
        Integer n = jdbc.queryForObject(
                "SELECT COUNT(*) FROM fk_gap_query WHERE status = ?", Integer.class, STATUS_OPEN);
        return n == null ? 0 : n;
    }

    public void markDrafted(long gapId, String pageId) {
        jdbc.update("UPDATE fk_gap_query SET status = ?, draft_page_id = ?, updated_at = CURRENT_TIMESTAMP WHERE id = ?",
                STATUS_DRAFTED, pageId, gapId);
    }

    public void markIgnored(long gapId) {
        jdbc.update("UPDATE fk_gap_query SET status = ?, updated_at = CURRENT_TIMESTAMP WHERE id = ?",
                STATUS_IGNORED, gapId);
    }

    /** 全量导出用（M1-C）：全部状态 */
    public List<Gap> listAll(int limit) {
        return jdbc.query("SELECT * FROM fk_gap_query ORDER BY id LIMIT ?",
                MAPPER, Math.min(Math.max(limit, 1), 100_000));
    }
}
