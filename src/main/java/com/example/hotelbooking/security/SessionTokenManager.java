package com.example.hotelbooking.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Component;

import com.example.hotelbooking.exception.InvalidRefreshTokenException;

@Component
public class SessionTokenManager {

    private static final Logger log = LoggerFactory.getLogger(SessionTokenManager.class);
    private static final int DEFAULT_MAX_SESSIONS = 5;

    private final RedisTemplate<String, String> redisTemplate;
    private final SecureRandom secureRandom = new SecureRandom();

    @Value("${jwt.refresh-token-expiration-ms:604800000}")
    private long refreshTokenExpirationMs = 604800000L;

    @Value("${jwt.access-token-expiration-ms:900000}")
    private long accessTokenExpirationMs = 900000L;

    @Value("${auth.max-active-sessions-per-user:" + DEFAULT_MAX_SESSIONS + "}")
    private int maxActiveSessionsPerUser = DEFAULT_MAX_SESSIONS;

    public record RotatedSession(Long userId, String deviceId, String newRefreshToken) {
    }

    public SessionTokenManager(RedisTemplate<String, String> redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    public String issueRefreshToken(Long userId, String rawDeviceId) {
        String deviceId = normalizeDeviceId(rawDeviceId);
        String familyId = UUID.randomUUID().toString().replace("-", "");
        return storeSessionToken(userId, deviceId, familyId);
    }

    public RotatedSession rotateRefreshToken(String incomingRefreshToken) {
        if (incomingRefreshToken == null || incomingRefreshToken.isBlank()) {
            throw new InvalidRefreshTokenException("Refresh token không được để trống.");
        }
        String cleanToken = incomingRefreshToken.trim();
        String tokenHash = sha256Hex(cleanToken);
        String activeKey = "rt:active:" + tokenHash;
        String usedKey = "rt:used:" + tokenHash;

        String activePayload = redisTemplate.opsForValue().get(activeKey);
        if (activePayload == null || activePayload.isBlank()) {
            // Kiểm tra Reuse Detection: nếu token cũ đã xoay vòng bị dùng lại -> thu hồi toàn bộ family!
            String reusedFamily = redisTemplate.opsForValue().get(usedKey);
            if (reusedFamily != null && !reusedFamily.isBlank()) {
                log.warn("Refresh token reuse detected for familyId={} — revoking entire token family.", reusedFamily);
                revokeTokenFamily(reusedFamily);
                throw new InvalidRefreshTokenException(
                        "Phát hiện sử dụng lại Refresh Token cũ. Phiên đăng nhập đã bị thu hồi vì lý do bảo mật.");
            }
            throw new InvalidRefreshTokenException("Refresh token không hợp lệ hoặc đã hết hạn.");
        }

        String[] parts = activePayload.split("\\|", 3);
        if (parts.length < 3) {
            redisTemplate.delete(activeKey);
            throw new InvalidRefreshTokenException("Dữ liệu phiên Refresh Token không hợp lệ.");
        }

        Long userId = Long.valueOf(parts[0]);
        String deviceId = parts[1];
        String familyId = parts[2];

        // Đánh dấu token cũ vào danh sách đã dùng (phục vụ Reuse Detection) và xóa khỏi active
        redisTemplate.delete(activeKey);
        redisTemplate.opsForValue().set(usedKey, familyId, refreshTokenExpirationMs, TimeUnit.MILLISECONDS);

        String newToken = storeSessionToken(userId, deviceId, familyId);
        return new RotatedSession(userId, deviceId, newToken);
    }

    public void revokeByRefreshToken(String rawRefreshToken) {
        if (rawRefreshToken == null || rawRefreshToken.isBlank()) {
            return;
        }
        String tokenHash = sha256Hex(rawRefreshToken.trim());
        String activeKey = "rt:active:" + tokenHash;
        String payload = redisTemplate.opsForValue().get(activeKey);
        redisTemplate.delete(activeKey);
        if (payload != null && !payload.isBlank()) {
            String[] parts = payload.split("\\|", 3);
            if (parts.length == 3) {
                Long userId = Long.valueOf(parts[0]);
                String familyId = parts[2];
                redisTemplate.delete("rt:family:" + familyId);
                removeFamilyFromUserList(userId, familyId);
            }
        }
    }

    public void revokeTokenFamily(String familyId) {
        String familyKey = "rt:family:" + familyId;
        String famPayload = redisTemplate.opsForValue().get(familyKey);
        redisTemplate.delete(familyKey);
        if (famPayload != null && !famPayload.isBlank()) {
            String[] parts = famPayload.split("\\|", 3);
            if (parts.length == 3) {
                Long userId = Long.valueOf(parts[0]);
                String currentHash = parts[2];
                redisTemplate.delete("rt:active:" + currentHash);
                removeFamilyFromUserList(userId, familyId);
            }
        }
    }

    public void revokeAllUserSessions(Long userId) {
        if (userId == null) {
            return;
        }
        String listKey = "rt:user_sessions:" + userId;
        String csv = redisTemplate.opsForValue().get(listKey);
        if (csv != null && !csv.isBlank()) {
            for (String entry : csv.split(",")) {
                String[] kv = entry.split(":", 2);
                String familyId = kv.length == 2 ? kv[1] : kv[0];
                String famPayload = redisTemplate.opsForValue().get("rt:family:" + familyId);
                if (famPayload != null) {
                    String[] fp = famPayload.split("\\|", 3);
                    if (fp.length == 3) {
                        redisTemplate.delete("rt:active:" + fp[2]);
                    }
                }
                redisTemplate.delete("rt:family:" + familyId);
            }
        }
        redisTemplate.delete(listKey);

        // Đánh dấu thời điểm thu hồi toàn bộ Access Token đang còn hạn của user
        long ttlMs = Math.max(accessTokenExpirationMs, 60_000L);
        redisTemplate.opsForValue().set(
                "revoked_after:" + userId,
                String.valueOf(System.currentTimeMillis()),
                ttlMs,
                TimeUnit.MILLISECONDS);
    }

    public void blacklistAccessToken(String jti, long remainingValidityMs) {
        if (jti == null || jti.isBlank() || remainingValidityMs <= 0) {
            return;
        }
        redisTemplate.opsForValue().set("bl:" + jti, "1", remainingValidityMs, TimeUnit.MILLISECONDS);
    }

    public boolean isAccessTokenBlacklisted(String jti) {
        if (jti == null || jti.isBlank()) {
            return false;
        }
        return Boolean.TRUE.equals(redisTemplate.hasKey("bl:" + jti));
    }

    public boolean isTokenRevokedForUser(Long userId, long tokenIssuedAtMs) {
        if (userId == null || tokenIssuedAtMs <= 0) {
            return false;
        }
        String val = redisTemplate.opsForValue().get("revoked_after:" + userId);
        if (val == null || val.isBlank()) {
            return false;
        }
        try {
            long revokedAfter = Long.parseLong(val);
            return tokenIssuedAtMs <= revokedAfter;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private String storeSessionToken(Long userId, String deviceId, String familyId) {
        byte[] bytes = new byte[48];
        secureRandom.nextBytes(bytes);
        String rawToken = HexFormat.of().formatHex(bytes);
        String tokenHash = sha256Hex(rawToken);

        String activePayload = userId + "|" + deviceId + "|" + familyId;
        String familyPayload = userId + "|" + deviceId + "|" + tokenHash;

        redisTemplate.opsForValue().set(
                "rt:active:" + tokenHash,
                activePayload,
                refreshTokenExpirationMs,
                TimeUnit.MILLISECONDS);
        redisTemplate.opsForValue().set(
                "rt:family:" + familyId,
                familyPayload,
                refreshTokenExpirationMs,
                TimeUnit.MILLISECONDS);

        upsertUserSessionList(userId, deviceId, familyId);
        return rawToken;
    }

    private void upsertUserSessionList(Long userId, String deviceId, String familyId) {
        String listKey = "rt:user_sessions:" + userId;
        String existing = redisTemplate.opsForValue().get(listKey);
        List<String> entries = new ArrayList<>();
        if (existing != null && !existing.isBlank()) {
            for (String item : existing.split(",")) {
                if (item.isBlank()) continue;
                String[] kv = item.split(":", 2);
                if (kv.length == 2 && kv[0].equals(deviceId) && !kv[1].equals(familyId)) {
                    // Cùng thiết bị đăng nhập mới -> thu hồi family cũ của chính thiết bị đó
                    revokeFamilyKeyOnly(kv[1]);
                } else if (!(kv.length == 2 && kv[1].equals(familyId))) {
                    entries.add(item);
                }
            }
        }
        entries.add(deviceId + ":" + familyId);

        while (entries.size() > maxActiveSessionsPerUser) {
            String evicted = entries.remove(0);
            String[] kv = evicted.split(":", 2);
            if (kv.length == 2) {
                revokeFamilyKeyOnly(kv[1]);
            }
        }

        redisTemplate.opsForValue().set(
                listKey,
                String.join(",", entries),
                refreshTokenExpirationMs,
                TimeUnit.MILLISECONDS);
    }

    private void revokeFamilyKeyOnly(String familyId) {
        String famPayload = redisTemplate.opsForValue().get("rt:family:" + familyId);
        redisTemplate.delete("rt:family:" + familyId);
        if (famPayload != null) {
            String[] fp = famPayload.split("\\|", 3);
            if (fp.length == 3) {
                redisTemplate.delete("rt:active:" + fp[2]);
            }
        }
    }

    private void removeFamilyFromUserList(Long userId, String familyId) {
        String listKey = "rt:user_sessions:" + userId;
        String existing = redisTemplate.opsForValue().get(listKey);
        if (existing == null || existing.isBlank()) {
            return;
        }
        List<String> filtered = Arrays.stream(existing.split(","))
                .filter(s -> !s.isBlank() && !s.endsWith(":" + familyId))
                .toList();
        if (filtered.isEmpty()) {
            redisTemplate.delete(listKey);
        } else {
            redisTemplate.opsForValue().set(
                    listKey,
                    String.join(",", filtered),
                    refreshTokenExpirationMs,
                    TimeUnit.MILLISECONDS);
        }
    }

    private String normalizeDeviceId(String rawDeviceId) {
        if (rawDeviceId == null || rawDeviceId.isBlank()) {
            return "default";
        }
        return rawDeviceId.trim().replaceAll("[^a-zA-Z0-9._-]", "").substring(0, Math.min(64, rawDeviceId.trim().length()));
    }

    public static String sha256Hex(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(input.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
