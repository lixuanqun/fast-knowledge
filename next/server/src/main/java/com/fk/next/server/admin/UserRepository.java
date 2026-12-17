package com.fk.next.server.admin;

import com.fk.next.server.auth.PasswordHasher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Map;

/** 用户管理仓储(M1-F,M0 表"账号:登录+用户管理") */
@Repository
public class UserRepository {

    private final JdbcTemplate jdbc;
    private final PasswordHasher hasher;

    public UserRepository(JdbcTemplate jdbc, PasswordHasher hasher) {
        this.jdbc = jdbc;
        this.hasher = hasher;
    }

    public List<Map<String, Object>> list() {
        return jdbc.queryForList(
                "SELECT id, username, display_name, role, status, created_at FROM fk_user ORDER BY id");
    }

    public boolean exists(String username) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT COUNT(*) > 0 FROM fk_user WHERE username = ?", Boolean.class, username));
    }

    public void create(String username, String password, String role, String displayName) {
        jdbc.update("INSERT INTO fk_user (username, password_hash, role, display_name) VALUES (?,?,?,?)",
                username, hasher.hash(password), role, displayName);
    }

    public int setRole(long userId, String role) {
        return jdbc.update("UPDATE fk_user SET role = ? WHERE id = ?", role, userId);
    }

    public int setStatus(long userId, String status) {
        return jdbc.update("UPDATE fk_user SET status = ? WHERE id = ?", status, userId);
    }

    public int setPassword(long userId, String password) {
        return jdbc.update("UPDATE fk_user SET password_hash = ? WHERE id = ?", hasher.hash(password), userId);
    }
}
