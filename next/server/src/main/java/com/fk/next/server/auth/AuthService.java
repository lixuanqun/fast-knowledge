package com.fk.next.server.auth;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * 认证服务：登录校验 + admin 引导（沿 2.x 默认账号 admin/admin123，首登改密留 M1）。
 */
@Component
public class AuthService {

    private final JdbcTemplate jdbc;
    private final PasswordHasher hasher;
    private final JwtUtil jwtUtil;

    public AuthService(JdbcTemplate jdbc, PasswordHasher hasher, JwtUtil jwtUtil) {
        this.jdbc = jdbc;
        this.hasher = hasher;
        this.jwtUtil = jwtUtil;
        bootstrapAdmin();
    }

    /** admin 账号不存在时创建（M0 默认 admin/admin123，登录后改密 M1 补） */
    private void bootstrapAdmin() {
        Integer count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM fk_user WHERE username = 'admin'", Integer.class);
        if (count != null && count == 0) {
            jdbc.update("INSERT INTO fk_user (username, password_hash, display_name, role) "
                            + "VALUES ('admin', ?, '管理员', 'ADMIN')",
                    hasher.hash("admin123"));
        }
    }

    public record LoginResult(long userId, String username, String displayName,
                              String role, String token) {}

    public LoginResult login(String username, String password) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT id, username, password_hash, display_name, role, status "
                        + "FROM fk_user WHERE username = ? LIMIT 1",
                username == null ? "" : username.trim());
        if (rows.isEmpty()) throw new AuthException("用户名或密码错误");
        Map<String, Object> u = rows.get(0);
        if (!"ACTIVE".equals(String.valueOf(u.get("status")))) throw new AuthException("账号已禁用");
        String hash = String.valueOf(u.get("password_hash"));
        if (!hasher.verify(password == null ? "" : password, hash)) {
            throw new AuthException("用户名或密码错误");
        }
        long userId = ((Number) u.get("id")).longValue();
        String uname = String.valueOf(u.get("username"));
        String role = String.valueOf(u.get("role"));
        String token = jwtUtil.createToken(userId, uname, role);
        return new LoginResult(userId, uname, String.valueOf(u.get("display_name")), role, token);
    }

    public static class AuthException extends RuntimeException {
        public AuthException(String message) { super(message); }
    }
}
