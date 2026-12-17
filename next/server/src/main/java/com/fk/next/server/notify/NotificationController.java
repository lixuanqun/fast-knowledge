package com.fk.next.server.notify;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/** 通知端点(M2-C):GET /api/notifications(未读)/ POST /api/notifications/read(游标推进) */
@RestController
@RequestMapping("/api/notifications")
public class NotificationController {

    private final NotificationService notifications;

    public NotificationController(NotificationService notifications) {
        this.notifications = notifications;
    }

    @GetMapping
    public Map<String, Object> unread(@RequestParam(defaultValue = "30") int limit, HttpServletRequest request) {
        long userId = userId(request);
        return Map.of("count", notifications.unreadCount(userId), "items", notifications.unread(userId, limit));
    }

    @PostMapping("/read")
    public Map<String, Object> read(HttpServletRequest request) {
        long userId = userId(request);
        notifications.markRead(userId);
        return Map.of("ok", true, "unread", notifications.unreadCount(userId));
    }

    private long userId(HttpServletRequest request) {
        Object uid = request.getAttribute("userId");
        return uid == null ? -1 : ((Number) uid).longValue();
    }
}
