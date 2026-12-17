package com.fk.next.server.page;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * 页面仓储（markdown 全文即 source of truth；块 id 持久化在 markdown 内）。
 * C2 条件的最小落地：产品语义状态落自有表。
 *
 * M0.5 页面状态机（搬 2.x WikiService 两态审核语义，扩为三态留驳回记录）：
 *   DRAFT（AI 起草）→ publish → PUBLISHED（version+1）
 *                   → reject  → REJECTED（保留，进采纳率分母）
 */
@Repository
public class PageRepository {

    public static final String STATUS_DRAFT = "DRAFT";
    public static final String STATUS_PUBLISHED = "PUBLISHED";
    public static final String STATUS_REJECTED = "REJECTED";
    public static final String STATUS_SUPERSEDED = "SUPERSEDED"; // M2-B:被取代=失效而非删除(bi-temporal)

    private final JdbcTemplate jdbc;

    private static final RowMapper<Page> MAPPER = (rs, i) -> new Page(
            rs.getString("id"),
            rs.getString("space_id"),
            rs.getString("title"),
            rs.getString("content_md"),
            rs.getString("status"),
            rs.getInt("version"),
            rs.getInt("ai_generated") == 1,
            rs.getString("source_summary"),
            rs.getString("verified_by"),
            rs.getTimestamp("verified_at"),
            rs.getTimestamp("verify_due_at"),
            rs.getString("superseded_by"),
            rs.getString("created_by"),
            rs.getTimestamp("created_at"),
            rs.getTimestamp("updated_at"));

    /** aiDraftMd 是大字段，不进常规读取；审核比对时经 findAiDraft 单取 */
    public record Page(String id, String spaceId, String title, String contentMd, String status,
                       int version, boolean aiGenerated, String sourceSummary,
                       String verifiedBy, Timestamp verifiedAt, Timestamp verifyDueAt,
                       String supersededBy, String createdBy,
                       Timestamp createdAt, Timestamp updatedAt) {
        /** 验证徽章态：未验证 / 已验证(有效期内) / 已过期 */
        public String verifyBadge() {
            if (verifiedAt == null) return "UNVERIFIED";
            if (verifyDueAt != null && verifyDueAt.getTime() < System.currentTimeMillis()) return "EXPIRED";
            return "VERIFIED";
        }
    }

    public PageRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Page create(String spaceId, String title, String contentMd) {
        return create(spaceId, title, contentMd, null);
    }

    /** M2-C 贡献统计:记录创建者 */
    public Page create(String spaceId, String title, String contentMd, String createdBy) {
        String id = newId();
        jdbc.update("INSERT INTO fk_page (id, space_id, title, content_md, created_by) VALUES (?,?,?,?,?)",
                id, spaceId, title, contentMd == null ? "" : contentMd, createdBy);
        return findById(id).orElseThrow();
    }

    /** AI 起草落库：DRAFT + ai_generated + 原始产出快照（溯源 + 转正 edited 比对，验收原则 2） */
    public Page createAiDraft(String spaceId, String title, String contentMd, String aiDraftMd, String sourceSummary) {
        return createAiDraft(spaceId, title, contentMd, aiDraftMd, sourceSummary, null);
    }

    /** 带源文件溯源（M1-B 导入文档：草稿 → fk_file 可追） */
    public Page createAiDraft(String spaceId, String title, String contentMd, String aiDraftMd,
                              String sourceSummary, String sourceFileId) {
        String id = newId();
        jdbc.update("""
                INSERT INTO fk_page (id, space_id, title, content_md, status, ai_generated, ai_draft_md, source_summary, source_file_id, created_by)
                VALUES (?,?,?,?,?,?,?,?,?, 'ai')""",
                id, spaceId, title, contentMd == null ? "" : contentMd,
                STATUS_DRAFT, 1, aiDraftMd, sourceSummary, sourceFileId);
        return findById(id).orElseThrow();
    }

    public Optional<Page> findById(String id) {
        List<Page> rows = jdbc.query("SELECT * FROM fk_page WHERE id = ?", MAPPER, id);
        return rows.stream().findFirst();
    }

    /** AI 原始产出快照（审核转正时比对用） */
    public String findAiDraft(String id) {
        List<String> rows = jdbc.query("SELECT ai_draft_md FROM fk_page WHERE id = ?",
                (rs, i) -> rs.getString(1), id);
        return rows.isEmpty() ? null : rows.get(0);
    }

    /** status 为 null/空时不过滤（兼容既有调用） */
    public List<Page> listBySpace(String spaceId, String status) {
        if (status == null || status.isBlank()) {
            return jdbc.query("SELECT * FROM fk_page WHERE space_id = ? ORDER BY updated_at DESC",
                    MAPPER, spaceId);
        }
        return jdbc.query("SELECT * FROM fk_page WHERE space_id = ? AND status = ? ORDER BY updated_at DESC",
                MAPPER, spaceId, status);
    }

    public List<Page> listBySpace(String spaceId) {
        return listBySpace(spaceId, null);
    }

    /** 跨空间按状态列表(reindex/运维用) */
    public List<Page> listAllByStatus(String status) {
        return jdbc.query("SELECT * FROM fk_page WHERE status = ? ORDER BY updated_at DESC", MAPPER, status);
    }

    public int updateContent(String id, String title, String contentMd) {
        return jdbc.update(
                "UPDATE fk_page SET title = ?, content_md = ?, updated_at = CURRENT_TIMESTAMP WHERE id = ?",
                title, contentMd, id);
    }

    /** DRAFT → PUBLISHED，version+1（仅 DRAFT 可转正，返回 0 表示状态不符） */
    public int publish(String id) {
        return jdbc.update("""
                UPDATE fk_page SET status = ?, version = version + 1, updated_at = CURRENT_TIMESTAMP
                WHERE id = ? AND status = ?""",
                STATUS_PUBLISHED, id, STATUS_DRAFT);
    }

    /** DRAFT → REJECTED（保留记录，进采纳率分母） */
    public int reject(String id) {
        return jdbc.update("""
                UPDATE fk_page SET status = ?, updated_at = CURRENT_TIMESTAMP
                WHERE id = ? AND status = ?""",
                STATUS_REJECTED, id, STATUS_DRAFT);
    }

    /** M2-B 取代：旧页失效（不删除），superseded_by 指向新页（bi-temporal 留痕） */
    public int supersede(String id, String byPageId) {
        return jdbc.update("""
                UPDATE fk_page SET status = ?, superseded_by = ?, updated_at = CURRENT_TIMESTAMP
                WHERE id = ?""",
                STATUS_SUPERSEDED, byPageId, id);
    }

    public int delete(String id) {
        return jdbc.update("DELETE FROM fk_page WHERE id = ?", id);
    }

    /** AI 起草总数（采纳率分母，含已转正/被驳回） */
    public int countAiDrafts(String spaceId) {
        Integer n = jdbc.queryForObject(
                "SELECT COUNT(*) FROM fk_page WHERE space_id = ? AND ai_generated = 1",
                Integer.class, spaceId);
        return n == null ? 0 : n;
    }

    /** 人工背书：记录 backer + 有效期（默认天数由调用方给） */
    public int verify(String id, String actor, Timestamp dueAt) {
        return jdbc.update("""
                UPDATE fk_page SET verified_by = ?, verified_at = CURRENT_TIMESTAMP, verify_due_at = ?,
                       updated_at = CURRENT_TIMESTAMP
                WHERE id = ? AND status = ?""",
                actor, dueAt, id, STATUS_PUBLISHED);
    }

    /** 撤销背书（AI 高置信质检或人工）：回到 UNVERIFIED 进验证队列 */
    public int unverify(String id) {
        return jdbc.update("""
                UPDATE fk_page SET verified_by = NULL, verified_at = NULL, verify_due_at = NULL,
                       updated_at = CURRENT_TIMESTAMP
                WHERE id = ?""", id);
    }

    /** 验证队列：已发布但(未背书 或 背书过期) */
    public List<Page> listVerifyQueue(String spaceId, int limit) {
        return jdbc.query("""
                SELECT * FROM fk_page WHERE space_id = ? AND status = ?
                  AND (verified_at IS NULL OR verify_due_at < CURRENT_TIMESTAMP)
                ORDER BY updated_at DESC LIMIT ?""",
                MAPPER, spaceId, STATUS_PUBLISHED, limit);
    }

    /** 验证覆盖率（§8.1 质量护栏）：已发布页中背书有效期内的比例 */
    public double verifyCoverage(String spaceId) {
        Integer total = jdbc.queryForObject(
                "SELECT COUNT(*) FROM fk_page WHERE space_id = ? AND status = ?",
                Integer.class, spaceId, STATUS_PUBLISHED);
        if (total == null || total == 0) return 0.0;
        Integer ok = jdbc.queryForObject(
                "SELECT COUNT(*) FROM fk_page WHERE space_id = ? AND status = ?"
                        + " AND verified_at IS NOT NULL AND (verify_due_at IS NULL OR verify_due_at >= CURRENT_TIMESTAMP)",
                Integer.class, spaceId, STATUS_PUBLISHED);
        return (ok == null ? 0 : ok) * 100.0 / total;
    }

    private String newId() {
        return "pg-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    }
}
