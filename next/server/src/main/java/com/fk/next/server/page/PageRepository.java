package com.fk.next.server.page;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * 页面仓储（M0：markdown 全文即 source of truth；块 id 持久化在 markdown 内）。
 * C2 条件的最小落地：产品语义状态落自有表。
 */
@Repository
public class PageRepository {

    private final JdbcTemplate jdbc;

    private static final RowMapper<Page> MAPPER = (rs, i) -> new Page(
            rs.getString("id"),
            rs.getString("space_id"),
            rs.getString("title"),
            rs.getString("content_md"),
            rs.getTimestamp("created_at"),
            rs.getTimestamp("updated_at"));

    public record Page(String id, String spaceId, String title, String contentMd,
                       Timestamp createdAt, Timestamp updatedAt) {}

    public PageRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Page create(String spaceId, String title, String contentMd) {
        String id = "pg-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        jdbc.update("INSERT INTO fk_page (id, space_id, title, content_md) VALUES (?,?,?,?)",
                id, spaceId, title, contentMd == null ? "" : contentMd);
        return findById(id).orElseThrow();
    }

    public Optional<Page> findById(String id) {
        List<Page> rows = jdbc.query("SELECT * FROM fk_page WHERE id = ?", MAPPER, id);
        return rows.stream().findFirst();
    }

    public List<Page> listBySpace(String spaceId) {
        return jdbc.query(
                "SELECT * FROM fk_page WHERE space_id = ? ORDER BY updated_at DESC",
                MAPPER, spaceId);
    }

    public int updateContent(String id, String title, String contentMd) {
        return jdbc.update(
                "UPDATE fk_page SET title = ?, content_md = ?, updated_at = CURRENT_TIMESTAMP WHERE id = ?",
                title, contentMd, id);
    }

    public int delete(String id) {
        return jdbc.update("DELETE FROM fk_page WHERE id = ?", id);
    }
}
