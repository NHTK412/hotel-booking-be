package com.example.hotelbooking.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import com.example.hotelbooking.exception.InvalidRefreshTokenException;

@ExtendWith(MockitoExtension.class)
@DisplayName("Unit Tests for Multi-Device SessionTokenManager, Reuse Detection & Blacklist (HBV2-9)")
class SessionTokenManagerTest {

    @Mock
    private RedisTemplate<String, String> redisTemplate;

    @Mock
    private ValueOperations<String, String> valueOperations;

    private SessionTokenManager sessionTokenManager;
    private final Map<String, String> fakeRedis = new HashMap<>();

    @BeforeEach
    void setUp() {
        fakeRedis.clear();
        lenient().when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        lenient().doAnswer(inv -> {
            fakeRedis.put(inv.getArgument(0), inv.getArgument(1));
            return null;
        }).when(valueOperations).set(anyString(), anyString(), anyLong(), eq(TimeUnit.MILLISECONDS));
        lenient().when(valueOperations.get(anyString())).thenAnswer(inv -> fakeRedis.get(inv.getArgument(0)));
        lenient().when(redisTemplate.hasKey(anyString())).thenAnswer(inv -> fakeRedis.containsKey(inv.getArgument(0)));
        lenient().when(redisTemplate.delete(anyString())).thenAnswer(inv -> fakeRedis.remove(inv.getArgument(0)) != null);

        sessionTokenManager = new SessionTokenManager(redisTemplate);
    }

    @Test
    @DisplayName("Multi-device login: Web và Mobile đăng nhập đồng thời không đá phiên của nhau")
    void multiDeviceSessions_CoexistWithoutKickingEachOther() {
        String webRt = sessionTokenManager.issueRefreshToken(10L, "web-chrome");
        String mobileRt = sessionTokenManager.issueRefreshToken(10L, "ios-iphone15");

        var rotatedWeb = sessionTokenManager.rotateRefreshToken(webRt);
        var rotatedMobile = sessionTokenManager.rotateRefreshToken(mobileRt);

        assertEquals(10L, rotatedWeb.userId());
        assertEquals("web-chrome", rotatedWeb.deviceId());
        assertEquals("ios-iphone15", rotatedMobile.deviceId());
        assertNotEquals(rotatedWeb.newRefreshToken(), rotatedMobile.newRefreshToken());
    }

    @Test
    @DisplayName("Reuse Detection: Dùng lại Refresh Token cũ đã xoay vòng sẽ thu hồi toàn bộ token family")
    void reuseDetection_RevokesEntireTokenFamily() {
        String rt1 = sessionTokenManager.issueRefreshToken(20L, "web-edge");
        var rotated = sessionTokenManager.rotateRefreshToken(rt1);
        String rt2 = rotated.newRefreshToken();

        // Kẻ tấn công dùng lại rt1 đã cũ -> báo động và thu hồi toàn bộ family!
        assertThrows(InvalidRefreshTokenException.class, () -> sessionTokenManager.rotateRefreshToken(rt1));

        // rt2 hợp lệ trước đó cũng lập tức bị vô hiệu hóa để bảo vệ tài khoản!
        assertThrows(InvalidRefreshTokenException.class, () -> sessionTokenManager.rotateRefreshToken(rt2));
    }

    @Test
    @DisplayName("Max 5 sessions: Thiết bị thứ 6 đăng nhập tự động thu hồi thiết bị cũ nhất")
    void maxFiveActiveSessions_EvictsOldestDevice() {
        String rtDev1 = sessionTokenManager.issueRefreshToken(30L, "dev-1");
        sessionTokenManager.issueRefreshToken(30L, "dev-2");
        sessionTokenManager.issueRefreshToken(30L, "dev-3");
        sessionTokenManager.issueRefreshToken(30L, "dev-4");
        String rtDev5 = sessionTokenManager.issueRefreshToken(30L, "dev-5");
        String rtDev6 = sessionTokenManager.issueRefreshToken(30L, "dev-6");

        assertThrows(InvalidRefreshTokenException.class, () -> sessionTokenManager.rotateRefreshToken(rtDev1));
        assertNotNull(sessionTokenManager.rotateRefreshToken(rtDev5));
        assertNotNull(sessionTokenManager.rotateRefreshToken(rtDev6));
    }

    @Test
    @DisplayName("Blacklist & Revoke All: Chặn ngay lập tức Access Token hiện tại và mọi phiên của User bị khóa")
    void blacklistAndUserWideRevocation_WorkImmediately() {
        long issuedBefore = System.currentTimeMillis() - 1000L;
        String rt = sessionTokenManager.issueRefreshToken(40L, "android");

        sessionTokenManager.blacklistAccessToken("jti-xyz", 60_000L);
        assertTrue(sessionTokenManager.isAccessTokenBlacklisted("jti-xyz"));
        assertFalse(sessionTokenManager.isAccessTokenBlacklisted("jti-other"));

        sessionTokenManager.revokeAllUserSessions(40L);
        assertThrows(InvalidRefreshTokenException.class, () -> sessionTokenManager.rotateRefreshToken(rt));
        assertTrue(sessionTokenManager.isTokenRevokedForUser(40L, issuedBefore));
    }
}
