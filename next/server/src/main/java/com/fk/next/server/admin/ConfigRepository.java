package com.fk.next.server.admin;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 运行时配置仓储(fk_config,M1-F):DB 覆盖 env 默认,管理界面配置即生效 */
@Repository
public class ConfigRepository {

    private final JdbcTemplate jdbc;

    public ConfigRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Map<String, String> all() {
        Map<String, String> out = new HashMap<>();
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT cfg_key, cfg_value FROM fk_config");
        for (Map<String, Object> r : rows) {
            out.put(String.valueOf(r.get("cfg_key")), r.get("cfg_value") == null ? "" : String.valueOf(r.get("cfg_value")));
        }
        return out;
    }

    public void put(String key, String value) {
        jdbc.update("MERGE INTO fk_config (cfg_key, cfg_value, updated_at) KEY(cfg_key) VALUES (?,?,CURRENT_TIMESTAMP)",
                key, value);
    }
}
