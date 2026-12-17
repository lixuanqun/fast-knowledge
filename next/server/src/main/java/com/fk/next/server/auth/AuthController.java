package com.fk.next.server.auth;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** 认证端点（M0 本地账号；M3-B LDAP 透明接入登录 + OIDC 代码流 + SSO meta） */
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

    /** 登录页元信息(开放):SSO 可用性 */
    @GetMapping("/sso-meta")
    public Map<String, Object> ssoMeta() {
        return Map.of("oidcEnabled", authService.oidcEnabled(), "ldapEnabled", authService.ldapEnabled());
    }

    @GetMapping("/oidc/login")
    public ResponseEntity<Void> oidcLogin() {
        if (!authService.oidcEnabled()) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();
        }
        return ResponseEntity.status(HttpStatus.FOUND)
                .header("Location", authService.oidcLoginUrl(authService.oidcState())).build();
    }

    @GetMapping("/oidc/callback")
    public ResponseEntity<Void> oidcCallback(@org.springframework.web.bind.annotation.RequestParam String code) {
        AuthService.LoginResult r = authService.oidcCallback(code);
        // 令牌经 query 回传登录页存 localStorage(一次性,登录页立即 replace 清除)
        return ResponseEntity.status(HttpStatus.FOUND)
                .header("Location", "/login?ssotoken=" + r.token()).build();
    }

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

    /** 自助改密(M0 首登改密承诺;JWT 鉴权内) */
    @PostMapping("/password")
    public ResponseEntity<?> changePassword(@RequestBody Map<String, String> body,
                                            jakarta.servlet.http.HttpServletRequest request) {
        String username = String.valueOf(request.getAttribute("username"));
        try {
            authService.changePassword(username, body.get("oldPassword"), body.get("newPassword"));
            return ResponseEntity.ok(Map.of("ok", true));
        } catch (AuthService.AuthException e) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("error", e.getMessage()));
        }
    }
}
