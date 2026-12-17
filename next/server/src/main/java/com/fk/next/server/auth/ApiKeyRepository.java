package com.fk.next.server.auth;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.security.MessageDigest;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 服务账号 API Key 仓储(M3-A,2.x 基因):SHA-256 hash 存储,明文前缀 fk- 仅创建时返回一次。
 * scope:READ(检索/读取类)/ WRITE(含起草/导入);last_used_at 观测集成活跃度。
 */
@Repository
public class ApiKeyRepository {

    private final JdbcTemplate jdbc;

    public ApiKeyRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record Created(String id, String plainKey) {}

    public Created create(String name, String scope, String createdBy) {
        String plain = "fk-" + UUID.randomUUID().toString().replace("-", "")
                + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        String id = "key-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        jdbc.update("INSERT INTO fk_api_key (id, name, key_hash, scope, created_by) VALUES (?,?,?,?,?)",
                id, name, hash(plain), scope, createdBy);
        return new Created(id, plain);
    }

    public Map<String, Object> verify(String plainKey) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT id, name, scope FROM fk_api_key WHERE key_hash = ? AND status = 'ACTIVE'",
                hash(plainKey));
        if (rows.isEmpty()) return null;
        jdbc.update("UPDATE fk_api_key SET last_used_at = CURRENT_TIMESTAMP WHERE id = ?",
                rows.get(0).get("id"));
        return rows.get(0);
    }

    public List<Map<String, Object>> list() {
        return jdbc.queryForList(
                "SELECT id, name, scope, status, created_by, last_used_at, created_at FROM fk_api_key ORDER BY id");
    }

    public int revoke(String id) {
        return jdbc.update("UPDATE fk_api_key SET status = 'REVOKED' WHERE id = ?", id);
    }

    public static String hash(String plain) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] d = md.digest(plain.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : d) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
