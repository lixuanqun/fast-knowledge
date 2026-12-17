package com.fk.next.server.draft;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.UUID;

/**
 * 起草任务表（fk_draft_task）——观测成败与失败原因（搬 2.x WikiCompileService 任务表纪律）。
 * 任务状态是产品语义状态，落自有表（C2）；agent 运行态归 AgentStateStore。
 */
@Repository
public class DraftTaskRepository {

    private final JdbcTemplate jdbc;

    public DraftTaskRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public String create(String topic) {
        String id = "dt-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        jdbc.update("INSERT INTO fk_draft_task (id, topic, status) VALUES (?,?, 'PENDING')", id, topic);
        return id;
    }

    public void markGenerating(String id) {
        jdbc.update("UPDATE fk_draft_task SET status = 'GENERATING' WHERE id = ?", id);
    }

    public void markDone(String id, String pageId) {
        jdbc.update("UPDATE fk_draft_task SET status = 'DONE', page_id = ?, finished_at = CURRENT_TIMESTAMP WHERE id = ?",
                pageId, id);
    }

    public void markFailed(String id, String error) {
        jdbc.update("UPDATE fk_draft_task SET status = 'FAILED', error = ?, finished_at = CURRENT_TIMESTAMP WHERE id = ?",
                truncate(error), id);
    }

    private String truncate(String s) {
        if (s == null) return null;
        return s.length() > 500 ? s.substring(0, 500) : s;
    }
}
