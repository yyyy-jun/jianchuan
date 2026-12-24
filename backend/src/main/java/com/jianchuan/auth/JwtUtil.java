package com.jianchuan.auth;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.SignatureAlgorithm;
import io.jsonwebtoken.security.Keys;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;

/**
 * JWT 令牌签发与解析
 *
 * <p>令牌格式：{@code Authorization: Bearer <token>}
 * <p>Token 内容：{sub: userId, username, nickname, role, exp}
 * <p>签发密钥：硬编码在 application.yml 里（演示够用），生产应放环境变量。
 */
@Component
public class JwtUtil {

    /**
     * 密钥长度至少 32 字节（256 bit）才能用 HS256。
     * 这里用 48 字节，宽松一点。
     */
    private static final String SECRET = "jianchuan-secret-key-for-jwt-signing-please-change";
    /** Token 有效期：7 天（毫秒） */
    private static final long EXPIRATION = 7L * 24 * 60 * 60 * 1000;

    private final SecretKey key = Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8));

    /**
     * 签发 Token
     */
    public String generate(Long userId, String username, String nickname, String role) {
        return Jwts.builder()
            .setSubject(String.valueOf(userId))
            .claim("username", username)
            .claim("nickname", nickname)
            .claim("role", role)
            .setIssuedAt(new Date())
            .setExpiration(new Date(System.currentTimeMillis() + EXPIRATION))
            .signWith(key, SignatureAlgorithm.HS256)
            .compact();
    }

    /**
     * 解析 Token，失败返回 null（签名不对、过期、格式错都算）
     */
    public Claims parse(String token) {
        try {
            return Jwts.parserBuilder()
                .setSigningKey(key)
                .build()
                .parseClaimsJws(token)
                .getBody();
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * 从 Token 里取 userId
     */
    public Long getUserId(String token) {
        Claims c = parse(token);
        return c == null ? null : Long.parseLong(c.getSubject());
    }
}
