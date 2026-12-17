package com.fk.next.server.admin;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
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
 * 用户管理端点(M1-F,系统 ADMIN 专属):
 *   GET  /api/users                      用户列表
 *   POST /api/users                      创建 {username,password,role,displayName}
 *   POST /api/users/{id}/role            改角色 {role}
 *   POST /api/users/{id}/status          启用/停用 {status}
 *   POST /api/users/{id}/password        重置密码 {password}
 */
@RestController
@RequestMapping("/api/users")
public class UserController {

    private final UserRepository users;

    public UserController(UserRepository users) {
        this.users = users;
    }

    @GetMapping
    public List<Map<String, Object>> list(HttpServletRequest request) {
        requireAdmin(request);
        return users.list();
    }

    @PostMapping
    public Map<String, Object> create(@RequestBody Map<String, String> body, HttpServletRequest request) {
        requireAdmin(request);
        String username = body.getOrDefault("username", "").strip();
        String password = body.getOrDefault("password", "");
        String role = body.getOrDefault("role", "USER");
        if (username.isEmpty() || password.length() < 6) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "username required, password >= 6 chars");
        }
        if (!List.of("USER", "ADMIN").contains(role)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "invalid role");
        }
        if (users.exists(username)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "username exists: " + username);
        }
        users.create(username, password, role, body.get("displayName"));
        return Map.of("ok", true, "username", username);
    }

    @PostMapping("/{id}/role")
    public Map<String, Object> setRole(@PathVariable long id, @RequestBody Map<String, String> body,
                                       HttpServletRequest request) {
        requireAdmin(request);
        String role = body.getOrDefault("role", "");
        if (!List.of("USER", "ADMIN").contains(role)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "invalid role");
        }
        return Map.of("ok", users.setRole(id, role) > 0);
    }

    @PostMapping("/{id}/status")
    public Map<String, Object> setStatus(@PathVariable long id, @RequestBody Map<String, String> body,
                                         HttpServletRequest request) {
        requireAdmin(request);
        String status = body.getOrDefault("status", "");
        if (!List.of("ACTIVE", "DISABLED").contains(status)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "invalid status");
        }
        return Map.of("ok", users.setStatus(id, status) > 0);
    }

    @PostMapping("/{id}/password")
    public Map<String, Object> setPassword(@PathVariable long id, @RequestBody Map<String, String> body,
                                           HttpServletRequest request) {
        requireAdmin(request);
        String password = body.getOrDefault("password", "");
        if (password.length() < 6) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "password >= 6 chars");
        }
        return Map.of("ok", users.setPassword(id, password) > 0);
    }

    private void requireAdmin(HttpServletRequest request) {
        if (!"ADMIN".equals(String.valueOf(request.getAttribute("role")))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "system ADMIN required");
        }
    }
}
