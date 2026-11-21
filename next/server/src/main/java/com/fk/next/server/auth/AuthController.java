package com.fk.next.server.auth;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** 认证端点（M0：本地账号登录；LDAP/OIDC 沿 2.x 模型 M3 接入） */
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;
    private final JwtUtil jwtUtil;

    public AuthController(AuthService authService, JwtUtil jwtUtil) {
        this.authService = authService;
        this.jwtUtil = jwtUtil;
    }

    public record LoginInput(String username, String password) {}

    @PostMapping("/login")
    public ResponseEntity<?> login(@RequestBody LoginInput in) {
        try {
            AuthService.LoginResult r = authService.login(in.username(), in.password());
            return ResponseEntity.ok(Map.of(
                    "token", r.token(),
                    "user", Map.of(
                            "userId", r.userId(),
                            "username", r.username(),
                            "displayName", r.displayName() == null ? r.username() : r.displayName(),
                            "role", r.role())));
        } catch (AuthService.AuthException e) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("error", e.getMessage()));
        }
    }

    @GetMapping("/me")
    public Map<String, Object> me(jakarta.servlet.http.HttpServletRequest request) {
        return Map.of(
                "userId", request.getAttribute("userId"),
                "username", request.getAttribute("username"),
                "role", request.getAttribute("role"));
    }
}
