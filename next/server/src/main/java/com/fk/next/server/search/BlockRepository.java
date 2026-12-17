package com.fk.next.server.search;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

/** 块索引仓储(fk_block,M1-D) */
@Repository
public class BlockRepository {

    public record BlockRow(String id, String pageId, String spaceId, int ord, String kind,
                           String contentMd, String embedVec) {}

    private final JdbcTemplate jdbc;

    public BlockRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void deleteByPage(String pageId) {
        jdbc.update("DELETE FROM fk_block WHERE page_id = ?", pageId);
    }

    public String insert(String pageId, String spaceId, int ord, String kind, String contentMd, String embedVec) {
        String id = "blk-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        jdbc.update("INSERT INTO fk_block (id, page_id, space_id, ord, kind, content_md, embed_vec) VALUES (?,?,?,?,?,?,?)",
                id, pageId, spaceId, ord, kind, contentMd, embedVec);
        return id;
    }

    public List<BlockRow> listAll() {
        return jdbc.query("SELECT id, page_id, space_id, ord, kind, content_md, embed_vec FROM fk_block ORDER BY page_id, ord",
                (rs, i) -> new BlockRow(rs.getString("id"), rs.getString("page_id"), rs.getString("space_id"),
                        rs.getInt("ord"), rs.getString("kind"), rs.getString("content_md"), rs.getString("embed_vec")));
    }

    public List<BlockRow> listByPage(String pageId) {
        return jdbc.query("SELECT id, page_id, space_id, ord, kind, content_md, embed_vec FROM fk_block WHERE page_id = ? ORDER BY ord",
                (rs, i) -> new BlockRow(rs.getString("id"), rs.getString("page_id"), rs.getString("space_id"),
                        rs.getInt("ord"), rs.getString("kind"), rs.getString("content_md"), rs.getString("embed_vec")),
                pageId);
    }

    public int countByPage(String pageId) {
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM fk_block WHERE page_id = ?", Integer.class, pageId);
        return n == null ? 0 : n;
    }
}
