package com.fk.next.server.lock;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.util.List;
import java.util.Map;

/**
 * 段落编辑锁仓储(M2-D):锁粒度 = 顶层块序(lock_key),TTL 60s 心跳续期。
 * 过期锁视为无锁(清理式抢占);发布合并走 fk_page.updated_at 乐观并发(PageController)。
 */
@Repository
public class LockRepository {

    private static final long TTL_MS = 60_000;

    private final JdbcTemplate jdbc;

    public LockRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** 尝试获锁:无锁/自己持有/他人过期 → 成功;他人有效锁 → 返回持有者信息 */
    public Map<String, Object> tryAcquire(String pageId, String lockKey, long userId, String username) {
        purge(pageId);
        List<Map<String, Object>> held = jdbc.queryForList(
                "SELECT user_id, username, expires_at FROM fk_page_lock WHERE page_id = ? AND lock_key = ?",
                pageId, lockKey);
        if (!held.isEmpty()) {
            long holder = ((Number) held.get(0).get("user_id")).longValue();
            if (holder != userId) return held.get(0);
        }
        jdbc.update("MERGE INTO fk_page_lock (page_id, lock_key, user_id, username, expires_at) "
                        + "KEY(page_id, lock_key) VALUES (?,?,?,?,?)",
                pageId, lockKey, userId, username, new Timestamp(System.currentTimeMillis() + TTL_MS));
        return null;
    }

    public void heartbeat(String pageId, String lockKey, long userId) {
        jdbc.update("UPDATE fk_page_lock SET expires_at = ? WHERE page_id = ? AND lock_key = ? AND user_id = ?",
                new Timestamp(System.currentTimeMillis() + TTL_MS), pageId, lockKey, userId);
    }

    public void release(String pageId, String lockKey, long userId) {
        jdbc.update("DELETE FROM fk_page_lock WHERE page_id = ? AND lock_key = ? AND user_id = ?",
                pageId, lockKey, userId);
    }

    public void releaseAll(String pageId, long userId) {
        jdbc.update("DELETE FROM fk_page_lock WHERE page_id = ? AND user_id = ?", pageId, userId);
    }

    /** 他人有效锁列表(编辑器横幅) */
    public List<Map<String, Object>> activeLocks(String pageId, long excludeUserId) {
        purge(pageId);
        return jdbc.queryForList(
                "SELECT lock_key, username, expires_at FROM fk_page_lock WHERE page_id = ? AND user_id <> ?",
                pageId, excludeUserId);
    }

    private void purge(String pageId) {
        jdbc.update("DELETE FROM fk_page_lock WHERE page_id = ? AND expires_at < CURRENT_TIMESTAMP", pageId);
    }
}
