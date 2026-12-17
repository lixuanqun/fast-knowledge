package com.fk.next.server.review;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.HashMap;
import java.util.Map;

/**
 * 审核留痕(fk_review_log)——采纳率观测的数据源(战略指令 §4.2-2:
 * M0 验收增加"AI 起草采纳率"观测;AI 产出全溯源,验收原则 2)。
 */
@Repository
public class ReviewLogRepository {

    public static final String PUBLISH_AS_IS = "PUBLISH_AS_IS";
    public static final String PUBLISH_EDITED = "PUBLISH_EDITED";
    public static final String PUBLISH_MANUAL = "PUBLISH_MANUAL";
    public static final String REJECT = "REJECT";

    private final JdbcTemplate jdbc;

    public ReviewLogRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void log(String pageId, String action, String actor) {
        jdbc.update("INSERT INTO fk_review_log (page_id, action, actor) VALUES (?,?,?)",
                pageId, action, actor);
    }

    /** action → count */
    public Map<String, Integer> actionCounts() {
        Map<String, Integer> counts = new HashMap<>();
        jdbc.query("SELECT action, COUNT(*) AS n FROM fk_review_log GROUP BY action",
                rs -> {
                    counts.put(rs.getString("action"), rs.getInt("n"));
                });
        return counts;
    }

    /** 全量导出用（M1-C） */
    public java.util.List<java.util.Map<String, Object>> listAll() {
        return jdbc.queryForList(
                "SELECT id, page_id, action, actor, created_at FROM fk_review_log ORDER BY id");
    }
}
