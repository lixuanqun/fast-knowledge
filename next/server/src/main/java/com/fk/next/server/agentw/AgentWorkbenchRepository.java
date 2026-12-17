package com.fk.next.server.agentw;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 自定义 Agent 仓储(M2-E 工作台) */
@Repository
public class AgentWorkbenchRepository {

    private final JdbcTemplate jdbc;

    public AgentWorkbenchRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public String create(String name, String kind, String sysPrompt, String tools, String spaceId, String createdBy) {
        String id = "ag-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        jdbc.update("""
                INSERT INTO fk_agent (id, name, kind, sys_prompt, tools, space_id, created_by)
                VALUES (?,?,?,?,?,?,?)""",
                id, name, kind, sysPrompt, tools == null ? "kb_search" : tools, spaceId, createdBy);
        return id;
    }

    public List<Map<String, Object>> list(boolean onlyEnabled) {
        return jdbc.queryForList(onlyEnabled
                ? "SELECT id, name, kind, tools, space_id, enabled, created_by FROM fk_agent WHERE enabled = 1 ORDER BY id"
                : "SELECT id, name, kind, tools, space_id, enabled, created_by FROM fk_agent ORDER BY id");
    }

    public Map<String, Object> find(String id) {
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT * FROM fk_agent WHERE id = ?", id);
        return rows.isEmpty() ? null : rows.get(0);
    }

    public Map<String, Object> findByName(String name) {
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT * FROM fk_agent WHERE name = ?", name);
        return rows.isEmpty() ? null : rows.get(0);
    }

    public int update(String id, String name, String kind, String sysPrompt, String tools, String spaceId, boolean enabled) {
        return jdbc.update("""
                UPDATE fk_agent SET name = ?, kind = ?, sys_prompt = ?, tools = ?, space_id = ?, enabled = ?
                WHERE id = ?""",
                name, kind, sysPrompt, tools, spaceId, enabled ? 1 : 0, id);
    }

    public int delete(String id) {
        return jdbc.update("DELETE FROM fk_agent WHERE id = ?", id);
    }
}
