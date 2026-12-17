package com.fk.next.server.auth;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;
import java.util.Map;

/**
 * JWT 认证过滤器（M0 轻实现：Servlet Filter，不引入 Spring Security）。
 *
 * 保护 /api/**（除 /api/auth/login）；/agui（M0 单实例演示）与 /mcp（API Key 留 M1）放行。
 * M3-A:Bearer fk-* 走服务账号 API Key（scope READ/WRITE；userId=-2 标识服务身份）。
 * 校验通过后 userId/username/role 以 request attribute 供 controller 取用。
 */
@Component
@Order(10)
public class JwtAuthFilter extends OncePerRequestFilter {

    private static final List<String> OPEN_PATHS = List.of("/api/auth/login");

    private final JwtUtil jwtUtil;
    private final ApiKeyRepository apiKeys;

    public JwtAuthFilter(JwtUtil jwtUtil, ApiKeyRepository apiKeys) {
        this.jwtUtil = jwtUtil;
        this.apiKeys = apiKeys;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        if (path.startsWith("/api/auth/login")) return true;
        if (path.startsWith("/api/auth/sso-meta")) return true;      // M3-B 登录页元信息
        if (path.startsWith("/api/auth/oidc/")) return true;         // M3-B OIDC 代码流(平台侧无本地凭证)
        // M3-A:IM 平台回调开放(边界=im.enabled 开关+平台适配层签名校验,部署文档注明)
        if (path.startsWith("/api/im/callback")) return true;
        if (path.startsWith("/api/im/wecom")) return true;    // 企微签名+AES 校验在适配层
        if (path.startsWith("/api/im/dingtalk")) return true; // 钉钉 HMAC 头校验在适配层
        if (!path.startsWith("/api/")) return true; // /mcp、/agui、静态资源 M0 放行
        return false;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        String header = request.getHeader("Authorization");
        if (header == null || !header.startsWith("Bearer ")) {
            unauthorized(response, "未登录或缺少凭证");
            return;
        }
        String token = header.substring(7);
        // M3-A 服务账号 API Key 分支
        if (token.startsWith("fk-")) {
            Map<String, Object> key = apiKeys.verify(token);
            if (key == null) {
                unauthorized(response, "API Key 无效或已吊销");
                return;
            }
            request.setAttribute("userId", -2L);
            request.setAttribute("username", "svc:" + key.get("name"));
            request.setAttribute("role", "WRITE".equals(key.get("scope")) ? "USER" : "READKEY");
            request.setAttribute("apiKeyScope", key.get("scope"));
            chain.doFilter(request, response);
            return;
        }
        try {
            var jwt = jwtUtil.verify(header.substring(7));
            request.setAttribute("userId", jwt.getClaim("userId").asLong());
            request.setAttribute("username", jwt.getClaim("username").asString());
            request.setAttribute("role", jwt.getClaim("role").asString());
            chain.doFilter(request, response);
        } catch (com.auth0.jwt.exceptions.JWTVerificationException e) {
            // 只捕 JWT 校验异常:下游业务异常必须透传(曾被宽 catch 误报 401,连接器排查实锤)
            unauthorized(response, "凭证无效或已过期");
        }
    }

    private void unauthorized(HttpServletResponse response, String message) throws IOException {
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write("{\"error\":\"" + message + "\"}");
    }
}
