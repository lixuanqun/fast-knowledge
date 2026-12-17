package com.fk.next.server.space;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

/** 空间与成员仓储(M1-E,沿 2.x KB ACL 模型) */
@Repository
public class SpaceRepository {

    public static final String ROLE_READ = "READ";
    public static final String ROLE_WRITE = "WRITE";
    public static final String ROLE_ADMIN = "ADMIN";

    private final JdbcTemplate jdbc;

    public record Space(String id, String name, String description) {}
    public record Member(long userId, String username, String role) {}

    public SpaceRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Space create(String name, String description) {
        String id = "sp-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        jdbc.update("INSERT INTO fk_space (id, name, description) VALUES (?,?,?)", id, name, description);
        return new Space(id, name, description);
    }

    public List<Space> listForUser(long userId, boolean systemAdmin) {
        if (systemAdmin) {
            return jdbc.query("SELECT id, name, description FROM fk_space ORDER BY id",
                    (rs, i) -> new Space(rs.getString("id"), rs.getString("name"), rs.getString("description")));
        }
        return jdbc.query("""
                SELECT s.id, s.name, s.description FROM fk_space s
                JOIN fk_space_member m ON m.space_id = s.id WHERE m.user_id = ? ORDER BY s.id""",
                (rs, i) -> new Space(rs.getString("id"), rs.getString("name"), rs.getString("description")),
                userId);
    }

    public boolean exists(String spaceId) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT COUNT(*) > 0 FROM fk_space WHERE id = ?", Boolean.class, spaceId));
    }

    /** 成员角色;非成员返回 null(系统 ADMIN 的隐式权限在 SpaceService 处理) */
    public String roleOf(String spaceId, long userId) {
        List<String> roles = jdbc.query(
                "SELECT role FROM fk_space_member WHERE space_id = ? AND user_id = ?",
                (rs, i) -> rs.getString("role"), spaceId, userId);
        return roles.isEmpty() ? null : roles.get(0);
    }

    public List<Member> members(String spaceId) {
        return jdbc.query("""
                SELECT m.user_id, u.username, m.role FROM fk_space_member m
                JOIN fk_user u ON u.id = m.user_id WHERE m.space_id = ? ORDER BY m.user_id""",
                (rs, i) -> new Member(rs.getLong("user_id"), rs.getString("username"), rs.getString("role")),
                spaceId);
    }

    public long userIdByName(String username) {
        List<Long> ids = jdbc.query("SELECT id FROM fk_user WHERE username = ?",
                (rs, i) -> rs.getLong("id"), username);
        return ids.isEmpty() ? -1 : ids.get(0);
    }

    public void addMember(String spaceId, long userId, String role) {
        jdbc.update("MERGE INTO fk_space_member (space_id, user_id, role) KEY(space_id, user_id) VALUES (?,?,?)",
                spaceId, userId, role);
    }

    public int removeMember(String spaceId, long userId) {
        return jdbc.update("DELETE FROM fk_space_member WHERE space_id = ? AND user_id = ?", spaceId, userId);
    }
}
