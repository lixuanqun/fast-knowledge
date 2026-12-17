package com.fk.next.server.kg;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 图谱四表仓储(M1-K):类型字典/实体/边(bi-temporal)/grounding 待裁决队列 */
@Repository
public class KgRepository {

    private final JdbcTemplate jdbc;

    public KgRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    private String id(String prefix) {
        return prefix + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    }

    public List<Map<String, Object>> types() {
        return jdbc.queryForList("SELECT name, kind, aliases FROM fk_kg_type ORDER BY kind, name");
    }

    public List<String> entityTypes() {
        return jdbc.queryForList("SELECT name FROM fk_kg_type WHERE kind = 'ENTITY'", String.class);
    }

    public List<String> relationTypes() {
        return jdbc.queryForList("SELECT name FROM fk_kg_type WHERE kind = 'RELATION'", String.class);
    }

    public String findEntityByName(String spaceId, String name) {
        List<String> ids = jdbc.query(
                "SELECT id FROM fk_kg_entity WHERE space_id = ? AND name = ?",
                (rs, i) -> rs.getString("id"), spaceId, name);
        return ids.isEmpty() ? null : ids.get(0);
    }

    public String createEntity(String spaceId, String name, String type, String description, String sourceBlockId) {
        String id = id("ent-");
        jdbc.update("INSERT INTO fk_kg_entity (id, space_id, name, type, description, source_block_id) VALUES (?,?,?,?,?,?)",
                id, spaceId, name, type, description, sourceBlockId);
        return id;
    }

    public void createEdge(String spaceId, String srcId, String dstId, String relation, String evidenceBlockId) {
        jdbc.update("""
                INSERT INTO fk_kg_edge (id, space_id, src_entity_id, dst_entity_id, relation, evidence_block_id)
                VALUES (?,?,?,?,?,?)""",
                id("edg-"), spaceId, srcId, dstId, relation, evidenceBlockId);
    }

    /** 某页块产出的边失效(bi-temporal:取代=失效而非删除) */
    public int invalidateEdgesByBlocks(List<String> blockIds) {
        if (blockIds.isEmpty()) return 0;
        String in = String.join(",", blockIds.stream().map(b -> "?").toList());
        return jdbc.update("UPDATE fk_kg_edge SET valid_until = CURRENT_TIMESTAMP WHERE evidence_block_id IN ("
                + in + ") AND valid_until IS NULL", blockIds.toArray());
    }

    public List<String> blockIdsOfPage(String pageId) {
        return jdbc.queryForList("SELECT id FROM fk_block WHERE page_id = ?", String.class, pageId);
    }

    /** 实体链接:名称/别名包含匹配(1 跳起点) */
    public List<Map<String, Object>> linkEntities(String spaceId, String question) {
        return jdbc.query("""
                SELECT e.id, e.name, e.type FROM fk_kg_entity e WHERE e.space_id = ?
                  AND (? LIKE '%' || e.name || '%' OR e.name LIKE '%' || ? || '%')""",
                (rs, i) -> Map.of("id", rs.getString("id"), "name", rs.getString("name"), "type", rs.getString("type")),
                spaceId, question, question);
    }

    /** 1-2 跳邻边(当前有效) */
    public List<Map<String, Object>> neighborEdges(String entityId, int hops) {
        if (hops <= 0) return List.of();
        return jdbc.queryForList("""
                SELECT * FROM fk_kg_edge WHERE valid_until IS NULL
                  AND (src_entity_id = ? OR dst_entity_id = ?) LIMIT 50""", entityId, entityId);
    }

    public Map<String, Object> entity(String id) {
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT * FROM fk_kg_entity WHERE id = ?", id);
        return rows.isEmpty() ? null : rows.get(0);
    }

    public String addGrounding(String spaceId, String proposedName, String type, String sourceBlockId) {
        String id = id("grd-");
        jdbc.update("INSERT INTO fk_kg_grounding (id, space_id, proposed_name, type, source_block_id) VALUES (?,?,?,?,?)",
                id, spaceId, proposedName, type, sourceBlockId);
        return id;
    }

    public List<Map<String, Object>> openGroundings(String spaceId) {
        return jdbc.queryForList(
                "SELECT * FROM fk_kg_grounding WHERE space_id = ? AND status = 'OPEN' ORDER BY id DESC LIMIT 50",
                spaceId);
    }

    /** 该名字是否已有裁决记录(NEW/MERGED/IGNORED)——防重建时重复入队 */
    public boolean hasDecidedGrounding(String spaceId, String name) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT COUNT(*) > 0 FROM fk_kg_grounding WHERE space_id = ? AND proposed_name = ? AND status <> 'OPEN'",
                Boolean.class, spaceId, name));
    }

    public int decideGrounding(String id, String status, String mergedTo) {
        return jdbc.update("UPDATE fk_kg_grounding SET status = ?, merged_to = ? WHERE id = ? AND status = 'OPEN'",
                status, mergedTo, id);
    }

    public Map<String, Object> stats(String spaceId) {
        Integer entities = jdbc.queryForObject(
                "SELECT COUNT(*) FROM fk_kg_entity WHERE space_id = ?", Integer.class, spaceId);
        Integer edges = jdbc.queryForObject(
                "SELECT COUNT(*) FROM fk_kg_edge WHERE space_id = ? AND valid_until IS NULL", Integer.class, spaceId);
        Integer open = jdbc.queryForObject(
                "SELECT COUNT(*) FROM fk_kg_grounding WHERE space_id = ? AND status = 'OPEN'", Integer.class, spaceId);
        return Map.of("entities", entities == null ? 0 : entities,
                "activeEdges", edges == null ? 0 : edges,
                "openGroundings", open == null ? 0 : open);
    }

    public Timestamp now() {
        return new Timestamp(System.currentTimeMillis());
    }
}
