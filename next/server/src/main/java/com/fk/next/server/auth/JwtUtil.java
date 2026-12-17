package com.fk.next.server.auth;

import com.auth0.jwt.JWT;
import com.auth0.jwt.algorithms.Algorithm;
import com.auth0.jwt.interfaces.DecodedJWT;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Date;

/**
 * JWT 签发与校验（沿 2.x JwtUtil 模式：HMAC256 + userId/username/role claims）。
 * secret 从环境变量注入，不落库不进 git。
 */
@Component
public class JwtUtil {

    private final String secret;
    private final long expireSeconds;

    public JwtUtil(@Value("${fk.jwt.secret:}") String secret,
                   @Value("${fk.jwt.expire-seconds:86400}") long expireSeconds) {
        // M0 兜底：未配置时用启动随机值（重启即失效，提示配置）
        this.secret = (secret == null || secret.isBlank())
                ? "m0-dev-" + Long.toHexString(System.nanoTime())
                : secret;
        this.expireSeconds = expireSeconds;
    }

    public String createToken(long userId, String username, String role) {
        return JWT.create()
                .withClaim("userId", userId)
                .withClaim("username", username)
                .withClaim("role", role)
                .withExpiresAt(new Date(System.currentTimeMillis() + expireSeconds * 1000))
                .sign(Algorithm.HMAC256(secret));
    }

    public DecodedJWT verify(String token) {
        return JWT.require(Algorithm.HMAC256(secret)).build().verify(token);
    }

    public boolean isConfigured() {
        return secret.startsWith("m0-dev-") == false;
    }
}
