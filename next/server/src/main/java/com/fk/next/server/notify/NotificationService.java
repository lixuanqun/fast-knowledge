package com.fk.next.server.notify;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

/**
 * 站内通知(M2-C 贡献激励配套):广播式通知 + 每用户已读游标。
 * 触发面:AI 草稿就绪 / 冲突候选 / 自动撤背书 / 缺口自动起草 / 背书完成。
 * 运营闭环的"可执行建议"推送面(核查结论:不给管理员看日志,只给能点的行动项)。
 */
@Service
public class NotificationService {

    private final JdbcTemplate jdbc;

    public NotificationService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void notify(String kind, String payload) {
        String p = payload == null ? "" : (payload.length() > 500 ? payload.substring(0, 500) : payload);
        jdbc.update("INSERT INTO fk_notification (kind, payload) VALUES (?,?)", kind, p);
    }

    public List<Map<String, Object>> unread(long userId, int limit) {
        long cursor = cursorOf(userId);
        return jdbc.queryForList("""
                SELECT * FROM fk_notification WHERE id > ? ORDER BY id DESC LIMIT ?""", cursor,
                Math.min(Math.max(limit, 1), 100));
    }

    public long unreadCount(long userId) {
        Long n = jdbc.queryForObject("SELECT COUNT(*) FROM fk_notification WHERE id > ?",
                Long.class, cursorOf(userId));
        return n == null ? 0 : n;
    }

    public void markRead(long userId) {
        Long max = jdbc.queryForObject("SELECT COALESCE(MAX(id),0) FROM fk_notification", Long.class);
        jdbc.update("MERGE INTO fk_notif_read (user_id, last_read_id) KEY(user_id) VALUES (?,?)",
                userId, max == null ? 0 : max);
    }

    private long cursorOf(long userId) {
        List<Long> rows = jdbc.queryForList("SELECT last_read_id FROM fk_notif_read WHERE user_id = ?",
                Long.class, userId);
        return rows.isEmpty() ? 0 : rows.get(0);
    }
}
