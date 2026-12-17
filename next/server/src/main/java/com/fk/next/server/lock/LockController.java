package com.fk.next.server.lock;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;

/**
 * 段落锁端点(M2-D):
 *   POST   /api/pages/{id}/lock            获锁 {lockKey};他人持有 → 409 + holder
 *   POST   /api/pages/{id}/lock/heartbeat  续期 {lockKey}
 *   DELETE /api/pages/{id}/lock            释放 {lockKey}(或全部)
 *   GET    /api/pages/{id}/locks           他人有效锁(编辑器横幅)
 */
@RestController
@RequestMapping("/api/pages/{id}")
public class LockController {

    private final LockRepository locks;

    public LockController(LockRepository locks) {
        this.locks = locks;
    }

    @PostMapping("/lock")
    public Map<String, Object> acquire(@PathVariable String id, @RequestBody Map<String, String> body,
                                       HttpServletRequest request) {
        String lockKey = body.getOrDefault("lockKey", "page");
        long userId = userId(request);
        Map<String, Object> holder = locks.tryAcquire(id, lockKey, userId, username(request));
        if (holder != null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "段落 " + lockKey + " 正由 " + holder.get("username") + " 编辑");
        }
        return Map.of("ok", true, "lockKey", lockKey);
    }

    @PostMapping("/lock/heartbeat")
    public Map<String, Object> heartbeat(@PathVariable String id, @RequestBody Map<String, String> body,
                                         HttpServletRequest request) {
        locks.heartbeat(id, body.getOrDefault("lockKey", "page"), userId(request));
        return Map.of("ok", true);
    }

    @DeleteMapping("/lock")
    public Map<String, Object> release(@PathVariable String id, @RequestBody(required = false) Map<String, String> body,
                                       HttpServletRequest request) {
        if (body == null || body.get("lockKey") == null) {
            locks.releaseAll(id, userId(request));
        } else {
            locks.release(id, body.get("lockKey"), userId(request));
        }
        return Map.of("ok", true);
    }

    @GetMapping("/locks")
    public List<Map<String, Object>> locks(@PathVariable String id, HttpServletRequest request) {
        return locks.activeLocks(id, userId(request));
    }

    private long userId(HttpServletRequest request) {
        Object uid = request.getAttribute("userId");
        return uid == null ? -1 : ((Number) uid).longValue();
    }

    private String username(HttpServletRequest request) {
        Object name = request.getAttribute("username");
        return name == null ? "unknown" : String.valueOf(name);
    }
}
