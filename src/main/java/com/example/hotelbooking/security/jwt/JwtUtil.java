package com.example.hotelbooking.security.jwt;

import java.nio.charset.StandardCharsets;
import java.security.Key;
import java.util.Date;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.example.hotelbooking.enums.UserRoleEnum;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.SignatureAlgorithm;
import io.jsonwebtoken.security.Keys;

@Component
public class JwtUtil {

    @Value("${jwt.secret-key}")
    private String secretKey;

    @Value("${jwt.access-token-expiration-ms:${jwt.expiration-ms:900000}}")
    private Long expirationMs;

    @Value("${jwt.refresh-token-expiration-ms:604800000}")
    private Long refreshTokenExpirationMs;

    public String generateToken(String email, UserRoleEnum role) {
        return generateToken(email, role, null, "default");
    }

    public String generateToken(String email, UserRoleEnum role, Long userId, String deviceId) {
        Key key = Keys.hmacShaKeyFor(secretKey.getBytes(StandardCharsets.UTF_8));
        long now = System.currentTimeMillis();
        String safeDevice = (deviceId == null || deviceId.isBlank()) ? "default" : deviceId.trim();

        var builder = Jwts.builder()
                .setId(UUID.randomUUID().toString())
                .setSubject(email)
                .claim("role", role.name())
                .claim("deviceId", safeDevice)
                .setIssuedAt(new Date(now))
                .setExpiration(new Date(now + expirationMs));

        if (userId != null) {
            builder.claim("uid", userId);
        }

        return builder.signWith(key, SignatureAlgorithm.HS256).compact();
    }

    public Claims extractClaims(String token) {
        Key key = Keys.hmacShaKeyFor(secretKey.getBytes(StandardCharsets.UTF_8));
        return Jwts.parserBuilder()
                .setSigningKey(key)
                .build()
                .parseClaimsJws(token)
                .getBody();
    }

    public Boolean isTokenValid(String token) {
        try {
            Claims claims = extractClaims(token);
            return !claims.getExpiration().before(new Date());
        } catch (Exception e) {
            return false;
        }
    }

    public String getEmail(String token) {
        return extractClaims(token).getSubject();
    }

    public String getProviderId(String token) {
        return extractClaims(token).getSubject();
    }

    public String getJti(String token) {
        return extractClaims(token).getId();
    }

    public String getDeviceId(String token) {
        Object dev = extractClaims(token).get("deviceId");
        return dev != null ? dev.toString() : "default";
    }

    public long getIssuedAtMs(String token) {
        Date iat = extractClaims(token).getIssuedAt();
        return iat != null ? iat.getTime() : 0L;
    }

    public long getRemainingValidityMs(String token) {
        try {
            Date exp = extractClaims(token).getExpiration();
            return Math.max(0L, exp.getTime() - System.currentTimeMillis());
        } catch (Exception e) {
            return 0L;
        }
    }

    public UserRoleEnum getRole(String token) {
        String roleStr = (String) extractClaims(token).get("role");
        return UserRoleEnum.valueOf(roleStr);
    }

    public Long getExpirationMs() {
        return expirationMs;
    }

    public Long getRefreshTokenExpirationMs() {
        return refreshTokenExpirationMs;
    }
}
