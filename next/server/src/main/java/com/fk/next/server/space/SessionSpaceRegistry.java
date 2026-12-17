package com.fk.next.server.space;

import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 会话 → 空间绑定(M1-E):问答请求携带 spaceId 时登记,kb_search 每会话工具实例
 * 在调用时查询,实现"检索权限内嵌两路分支"的会话面(页面 CRUD 面走 SpaceService 直接校验)。
 */
@Component
public class SessionSpaceRegistry {

    private final Map<String, String> sessionSpace = new ConcurrentHashMap<>();

    public void bind(String sessionId, String spaceId) {
        if (sessionId != null && spaceId != null && !spaceId.isBlank()) {
            sessionSpace.put(sessionId, spaceId);
        }
    }

    public String spaceOf(String sessionId) {
        return sessionId == null ? "default" : sessionSpace.getOrDefault(sessionId, "default");
    }
}
