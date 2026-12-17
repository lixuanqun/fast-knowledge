package com.fk.next.server.verify;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 验证质检日志仓储(fk_verify_log,M2-A)。
 * Guru Quality Log 形态:每次 AI 质检留 verdict + confidence + reasons;
 * 高置信 NEEDS_REVERIFY 触发 AUTO_UNVERIFY(反转默认态:AI 自动运营,人背书例外)。
 */
@Repository
public class VerifyLogRepository {

    public static final String VERDICT_OK = "OK";
    public static final String VERDICT_NEEDS_REVERIFY = "NEEDS_REVERIFY";
    public static final String AUTO_UNVERIFY = "AUTO_UNVERIFY";

    private final JdbcTemplate jdbc;

    public record VerifyLog(long id, String pageId, String verdict, double confidence,
                            String reasons, String autoAction, Timestamp createdAt) {}

    public VerifyLogRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void log(String pageId, String verdict, double confidence, String reasons, String autoAction) {
        jdbc.update("""
                INSERT INTO fk_verify_log (page_id, verdict, confidence, reasons, auto_action)
                VALUES (?,?,?,?,?)""",
                pageId, verdict, confidence,
                reasons == null ? null : (reasons.length() > 1000 ? reasons.substring(0, 1000) : reasons),
                autoAction);
    }

    /** 每页最新一条质检(pageId → log),验证队列 UI 展示 AI 建议用 */
    public Map<String, VerifyLog> latestByPage(List<String> pageIds) {
        Map<String, VerifyLog> out = new HashMap<>();
        if (pageIds.isEmpty()) return out;
        String in = String.join(",", pageIds.stream().map(id -> "?").toList());
        jdbc.query("""
                SELECT v.* FROM fk_verify_log v
                JOIN (SELECT page_id, MAX(id) AS mid FROM fk_verify_log
                      WHERE page_id IN (%s) GROUP BY page_id) t ON v.id = t.mid""".formatted(in),
                rs -> {
                    out.put(rs.getString("page_id"), new VerifyLog(
                            rs.getLong("id"), rs.getString("page_id"), rs.getString("verdict"),
                            rs.getDouble("confidence"), rs.getString("reasons"),
                            rs.getString("auto_action"), rs.getTimestamp("created_at")));
                },
                pageIds.toArray());
        return out;
    }

    /** 全量导出用(M1-C 扩展) */
    public List<Map<String, Object>> listAll() {
        return jdbc.queryForList(
                "SELECT id, page_id, verdict, confidence, reasons, auto_action, created_at "
                        + "FROM fk_verify_log ORDER BY id");
    }
}
