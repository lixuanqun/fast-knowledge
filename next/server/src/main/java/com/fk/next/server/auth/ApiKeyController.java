package com.fk.next.server.auth;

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
 * 服务账号 API Key 端点(M3-A,系统 ADMIN):
 *   POST   /api/keys          创建 {name, scope} → 明文仅此次返回
 *   GET    /api/keys          列表(无明文)
 *   DELETE /api/keys/{id}     吊销
 * 使用:Authorization: Bearer fk-...(JwtAuthFilter 分支);scope READ 只读 / WRITE 含写。
 */
@RestController
@RequestMapping("/api/keys")
public class ApiKeyController {

    private final ApiKeyRepository keys;

    public ApiKeyController(ApiKeyRepository keys) {
        this.keys = keys;
    }

    @PostMapping
    public Map<String, Object> create(@RequestBody Map<String, String> body, HttpServletRequest request) {
        requireAdmin(request);
        String name = body.getOrDefault("name", "").strip();
        String scope = body.getOrDefault("scope", "READ");
        if (name.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "name is required");
        if (!List.of("READ", "WRITE").contains(scope)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "scope must be READ|WRITE");
        }
        ApiKeyRepository.Created c = keys.create(name, scope, String.valueOf(request.getAttribute("username")));
        return Map.of("id", c.id(), "plainKey", c.plainKey(),
                "notice", "明文仅此一次返回,请即存于调用方密钥管理");
    }

    @GetMapping
    public List<Map<String, Object>> list(HttpServletRequest request) {
        requireAdmin(request);
        return keys.list();
    }

    @DeleteMapping("/{id}")
    public Map<String, Object> revoke(@PathVariable String id, HttpServletRequest request) {
        requireAdmin(request);
        return Map.of("ok", keys.revoke(id) > 0);
    }

    private void requireAdmin(HttpServletRequest request) {
        if (!"ADMIN".equals(String.valueOf(request.getAttribute("role")))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "system ADMIN required");
        }
    }
}
