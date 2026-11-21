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

/**
 * JWT 认证过滤器（M0 轻实现：Servlet Filter，不引入 Spring Security）。
 *
 * 保护 /api/**（除 /api/auth/login）；/agui（M0 单实例演示）与 /mcp（API Key 留 M1）放行。
 * 校验通过后 userId/username/role 以 request attribute 供 controller 取用。
 */
@Component
@Order(10)
public class JwtAuthFilter extends OncePerRequestFilter {

    private static final List<String> OPEN_PATHS = List.of("/api/auth/login");

    private final JwtUtil jwtUtil;

    public JwtAuthFilter(JwtUtil jwtUtil) {
        this.jwtUtil = jwtUtil;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        if (path.startsWith("/api/auth/login")) return true;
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
        try {
            var jwt = jwtUtil.verify(header.substring(7));
            request.setAttribute("userId", jwt.getClaim("userId").asLong());
            request.setAttribute("username", jwt.getClaim("username").asString());
            request.setAttribute("role", jwt.getClaim("role").asString());
            chain.doFilter(request, response);
        } catch (Exception e) {
            unauthorized(response, "凭证无效或已过期");
        }
    }

    private void unauthorized(HttpServletResponse response, String message) throws IOException {
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write("{\"error\":\"" + message + "\"}");
    }
}
