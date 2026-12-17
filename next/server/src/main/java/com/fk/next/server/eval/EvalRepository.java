package com.fk.next.server.eval;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 评测四表仓储(M1-G,搬 2.x WP3 表模型:dataset/case/run/run_item) */
@Repository
public class EvalRepository {

    private final JdbcTemplate jdbc;

    public EvalRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    private String id(String prefix) {
        return prefix + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    }

    public String createDataset(String name, String spaceId, int topK) {
        String id = id("ev-");
        jdbc.update("INSERT INTO fk_eval_dataset (id, name, space_id, top_k) VALUES (?,?,?,?)",
                id, name, spaceId, topK);
        return id;
    }

    public List<Map<String, Object>> listDatasets() {
        return jdbc.queryForList("SELECT * FROM fk_eval_dataset ORDER BY id");
    }

    public Map<String, Object> dataset(String id) {
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT * FROM fk_eval_dataset WHERE id = ?", id);
        return rows.isEmpty() ? null : rows.get(0);
    }

    public String createCase(String datasetId, String question, String expectedPageIds, String expectedKeywords) {
        String id = id("ec-");
        jdbc.update("INSERT INTO fk_eval_case (id, dataset_id, question, expected_page_ids, expected_keywords) VALUES (?,?,?,?,?)",
                id, datasetId, question, expectedPageIds, expectedKeywords);
        return id;
    }

    public List<Map<String, Object>> listCases(String datasetId) {
        return jdbc.queryForList("SELECT * FROM fk_eval_case WHERE dataset_id = ? ORDER BY id", datasetId);
    }

    public int setCaseEnabled(String caseId, boolean enabled) {
        return jdbc.update("UPDATE fk_eval_case SET enabled = ? WHERE id = ?", enabled ? 1 : 0, caseId);
    }

    public int deleteCase(String caseId) {
        return jdbc.update("DELETE FROM fk_eval_case WHERE id = ?", caseId);
    }

    public String createRun(String datasetId, boolean withJudge) {
        String id = id("er-");
        jdbc.update("INSERT INTO fk_eval_run (id, dataset_id, with_judge) VALUES (?,?,?)",
                id, datasetId, withJudge ? 1 : 0);
        return id;
    }

    public void finishRun(String runId, String status, String metricsJson) {
        jdbc.update("UPDATE fk_eval_run SET status = ?, metrics_json = ?, finished_at = CURRENT_TIMESTAMP WHERE id = ?",
                status, metricsJson, runId);
    }

    public Map<String, Object> run(String runId) {
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT * FROM fk_eval_run WHERE id = ?", runId);
        return rows.isEmpty() ? null : rows.get(0);
    }

    public List<Map<String, Object>> runsOf(String datasetId) {
        return jdbc.queryForList("SELECT * FROM fk_eval_run WHERE dataset_id = ? ORDER BY id DESC LIMIT 20", datasetId);
    }

    public List<Map<String, Object>> itemsOf(String runId) {
        return jdbc.queryForList("SELECT * FROM fk_eval_run_item WHERE run_id = ? ORDER BY id", runId);
    }

    public void insertItem(String runId, String caseId, String question, String hitPageIds,
                           Integer firstHitRank, double recall, boolean keywordHit,
                           Double faithfulness, long latencyMs) {
        jdbc.update("""
                INSERT INTO fk_eval_run_item (id, run_id, case_id, question, hit_page_ids, first_hit_rank,
                                              recall, keyword_hit, faithfulness, latency_ms)
                VALUES (?,?,?,?,?,?,?,?,?,?)""",
                id("ei-"), runId, caseId, question, hitPageIds, firstHitRank, recall,
                keywordHit ? 1 : 0, faithfulness, latencyMs);
    }
}
