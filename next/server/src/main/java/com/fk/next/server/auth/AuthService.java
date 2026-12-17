package com.fk.next.server.auth;

import com.fk.next.server.admin.ConfigService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import javax.naming.Context;
import javax.naming.directory.InitialDirContext;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Hashtable;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 认证服务：本地账号 + LDAP + OIDC（M3-B 企业统一身份，本地管理员兜底——2.x 基因）。
 *   登录顺序:LDAP(启用时)→ 本地;OIDC 走 /api/auth/oidc/* 代码流;SSO 用户自动 upsert(role USER)。
 *   配置键:ldap.enabled/ldap.url/ldap.bind-template({0}=用户名);
 *         oidc.enabled/oidc.issuer/oidc.client-id/oidc.client-secret/oidc.redirect-uri。
 */
@Component
public class AuthService {

    private final JdbcTemplate jdbc;
    private final PasswordHasher hasher;
    private final JwtUtil jwtUtil;
    private final ConfigService config;
    private final ObjectMapper json = new ObjectMapper();
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build();

    public AuthService(JdbcTemplate jdbc, PasswordHasher hasher, JwtUtil jwtUtil, ConfigService config) {
        this.jdbc = jdbc;
        this.hasher = hasher;
        this.jwtUtil = jwtUtil;
        this.config = config;
        bootstrapAdmin();
    }

    /** admin 账号不存在时创建（M0 默认 admin/admin123，登录后改密 M1 补） */
    private void bootstrapAdmin() {
        Integer count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM fk_user WHERE username = 'admin'", Integer.class);
        if (count != null && count == 0) {
            jdbc.update("INSERT INTO fk_user (username, password_hash, display_name, role) "
                            + "VALUES ('admin', ?, '管理员', 'ADMIN')",
                    hasher.hash("admin123"));
        }
    }

    public record LoginResult(long userId, String username, String displayName,
                              String role, String token) {}

    public LoginResult login(String username, String password) {
        // M3-B:LDAP 优先(启用时),失败回落本地(管理员兜底)
        if ("true".equalsIgnoreCase(config.get("ldap.enabled")) && ldapBind(username, password)) {
            Map<String, Object> u = upsertSsoUser(username, username);
            return resultOf(u);
        }
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT id, username, password_hash, display_name, role, status "
                        + "FROM fk_user WHERE username = ? LIMIT 1",
                username == null ? "" : username.trim());
        if (rows.isEmpty()) throw new AuthException("用户名或密码错误");
        Map<String, Object> u = rows.get(0);
        if (!"ACTIVE".equals(String.valueOf(u.get("status")))) throw new AuthException("账号已禁用");
        String hash = String.valueOf(u.get("password_hash"));
        if (!hasher.verify(password == null ? "" : password, hash)) {
            throw new AuthException("用户名或密码错误");
        }
        return resultOf(u);
    }

    private LoginResult resultOf(Map<String, Object> u) {
        long userId = ((Number) u.get("id")).longValue();
        String uname = String.valueOf(u.get("username"));
        String role = String.valueOf(u.get("role"));
        String token = jwtUtil.createToken(userId, uname, role);
        return new LoginResult(userId, uname, String.valueOf(u.get("display_name")), role, token);
    }

    /** JNDI simple bind 校验(JDK 内置 LDAP provider,零新依赖) */
    private boolean ldapBind(String username, String password) {
        if (username == null || username.isBlank() || password == null || password.isEmpty()) return false;
        String template = config.get("ldap.bind-template");
        if (template.isBlank()) template = "uid={0}";
        Hashtable<String, String> env = new Hashtable<>();
        env.put(Context.INITIAL_CONTEXT_FACTORY, "com.sun.jndi.ldap.LdapCtxFactory");
        env.put(Context.PROVIDER_URL, config.get("ldap.url"));
        env.put(Context.SECURITY_AUTHENTICATION, "simple");
        env.put(Context.SECURITY_PRINCIPAL, template.replace("{0}", username));
        env.put(Context.SECURITY_CREDENTIALS, password);
        InitialDirContext ctx = null;
        try {
            ctx = new InitialDirContext(env);
            return true;
        } catch (Exception e) {
            return false;
        } finally {
            if (ctx != null) {
                try { ctx.close(); } catch (Exception ignored) { /* 关闭失败不影响判定 */ }
            }
        }
    }

    // ---------- OIDC(M3-B) ----------

    public boolean oidcEnabled() {
        return "true".equalsIgnoreCase(config.get("oidc.enabled"));
    }

    public boolean ldapEnabled() {
        return "true".equalsIgnoreCase(config.get("ldap.enabled"));
    }

    /** OIDC state 防 CSRF(一次性随机;M3 简化:不存服务端会话,回调以 code 换 token 为准) */
    public String oidcState() {
        return UUID.randomUUID().toString().replace("-", "");
    }

    public String oidcLoginUrl(String state) {
        String issuer = config.get("oidc.issuer").replaceAll("/+$", "");
        return issuer + "/authorize?response_type=code"
                + "&client_id=" + enc(config.get("oidc.client-id"))
                + "&redirect_uri=" + enc(redirectUri())
                + "&scope=openid%20profile%20email"
                + "&state=" + state;
    }

    /** 代码流:token 交换 → userinfo → upsert → 本地 JWT */
    public LoginResult oidcCallback(String code) {
        String issuer = config.get("oidc.issuer").replaceAll("/+$", "");
        try {
            String form = "grant_type=authorization_code&code=" + enc(code)
                    + "&redirect_uri=" + enc(redirectUri())
                    + "&client_id=" + enc(config.get("oidc.client-id"))
                    + "&client_secret=" + enc(config.get("oidc.client-secret"));
            HttpResponse<String> tok = http.send(HttpRequest.newBuilder()
                            .uri(URI.create(issuer + "/token"))
                            .header("Content-Type", "application/x-www-form-urlencoded")
                            .POST(HttpRequest.BodyPublishers.ofString(form)).build(),
                    HttpResponse.BodyHandlers.ofString());
            if (tok.statusCode() != 200) throw new AuthException("OIDC token 交换失败 HTTP " + tok.statusCode());
            String access = json.readTree(tok.body()).path("access_token").asText("");
            HttpResponse<String> ui = http.send(HttpRequest.newBuilder()
                            .uri(URI.create(issuer + "/userinfo"))
                            .header("Authorization", "Bearer " + access).build(),
                    HttpResponse.BodyHandlers.ofString());
            if (ui.statusCode() != 200) throw new AuthException("OIDC userinfo 失败 HTTP " + ui.statusCode());
            JsonNode info = json.readTree(ui.body());
            String username = info.path("preferred_username").asText(info.path("sub").asText(""));
            String display = info.path("name").asText(username);
            if (username.isEmpty()) throw new AuthException("OIDC 无用户名声明");
            return resultOf(upsertSsoUser(username, display));
        } catch (AuthException e) {
            throw e;
        } catch (Exception e) {
            throw new AuthException("OIDC 登录失败: " + e.getMessage());
        }
    }

    private String redirectUri() {
        String cfg = config.get("oidc.redirect-uri");
        return cfg.isBlank() ? "http://127.0.0.1:18080/api/auth/oidc/callback" : cfg;
    }

    /** SSO 用户自动开通(role USER;本地密码随机不可用——本地管理员兜底另走 admin) */
    private Map<String, Object> upsertSsoUser(String username, String displayName) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT id, username, password_hash, display_name, role, status FROM fk_user WHERE username = ?",
                username);
        if (rows.isEmpty()) {
            jdbc.update("INSERT INTO fk_user (username, password_hash, display_name, role) VALUES (?,?,?,'USER')",
                    username, hasher.hash("sso-" + UUID.randomUUID()), displayName);
            rows = jdbc.queryForList(
                    "SELECT id, username, password_hash, display_name, role, status FROM fk_user WHERE username = ?",
                    username);
        }
        Map<String, Object> u = rows.get(0);
        if (!"ACTIVE".equals(String.valueOf(u.get("status")))) throw new AuthException("账号已禁用");
        return u;
    }

    private String enc(String s) {
        return URLEncoder.encode(s == null ? "" : s, StandardCharsets.UTF_8);
    }

    /** 自助改密(M0 表"首登改密"承诺):校验旧密码后更新 */
    public void changePassword(String username, String oldPassword, String newPassword) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT id, password_hash FROM fk_user WHERE username = ?", username);
        if (rows.isEmpty()) throw new AuthException("用户不存在");
        if (!hasher.verify(oldPassword == null ? "" : oldPassword, String.valueOf(rows.get(0).get("password_hash")))) {
            throw new AuthException("旧密码错误");
        }
        if (newPassword == null || newPassword.length() < 6) throw new AuthException("新密码至少 6 位");
        jdbc.update("UPDATE fk_user SET password_hash = ? WHERE username = ?",
                hasher.hash(newPassword), username);
    }

    public static class AuthException extends RuntimeException {
        public AuthException(String message) { super(message); }
    }
}
