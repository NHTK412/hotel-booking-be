package com.example.hotelbooking.security;

import java.util.concurrent.TimeUnit;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Component;

import com.example.hotelbooking.exception.TooManyRequestsException;

@Component
public class AuthRateLimiter {

    private final RedisTemplate<String, String> redisTemplate;

    @Value("${auth.rate-limit.per-minute:10}")
    private int authRateLimitPerMinute = 10;

    @Value("${auth.otp.resend-cooldown-seconds:60}")
    private long otpResendCooldownSeconds = 60L;

    @Value("${auth.login.max-attempts:5}")
    private int maxLoginAttempts = 5;

    @Value("${auth.login.lockout-minutes:15}")
    private long loginLockoutMinutes = 15L;

    public AuthRateLimiter(RedisTemplate<String, String> redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    public void checkIpRateLimit(String action, String clientIp) {
        String ip = (clientIp == null || clientIp.isBlank()) ? "unknown" : clientIp.trim();
        String key = "rl:auth:" + action + ":" + ip;
        Long count = redisTemplate.opsForValue().increment(key);
        if (count != null && count == 1L) {
            redisTemplate.expire(key, 60, TimeUnit.SECONDS);
        }
        if (count != null && count > authRateLimitPerMinute) {
            Long ttl = redisTemplate.getExpire(key, TimeUnit.SECONDS);
            long retryAfter = (ttl != null && ttl > 0) ? ttl : 60L;
            throw new TooManyRequestsException(
                    "Quá nhiều yêu cầu xác thực trong thời gian ngắn. Vui lòng thử lại sau " + retryAfter + " giây.",
                    retryAfter);
        }
    }

    public void checkAndSetOtpCooldown(String email) {
        String key = "otp:cooldown:" + email.toLowerCase().trim();
        Boolean acquired = redisTemplate.opsForValue()
                .setIfAbsent(key, "1", otpResendCooldownSeconds, TimeUnit.SECONDS);
        if (Boolean.FALSE.equals(acquired)) {
            Long ttl = redisTemplate.getExpire(key, TimeUnit.SECONDS);
            long retryAfter = (ttl != null && ttl > 0) ? ttl : otpResendCooldownSeconds;
            throw new TooManyRequestsException(
                    "Vui lòng đợi " + retryAfter + " giây trước khi yêu cầu gửi lại mã OTP.",
                    retryAfter);
        }
    }

    public void ensureLoginNotLocked(String email) {
        String lockKey = "login:lock:" + email.toLowerCase().trim();
        if (Boolean.TRUE.equals(redisTemplate.hasKey(lockKey))) {
            Long ttl = redisTemplate.getExpire(lockKey, TimeUnit.SECONDS);
            long retryAfter = (ttl != null && ttl > 0) ? ttl : loginLockoutMinutes * 60L;
            throw new TooManyRequestsException(
                    "Tài khoản tạm thời bị khóa đăng nhập do nhập sai mật khẩu nhiều lần. Vui lòng thử lại sau.",
                    retryAfter);
        }
    }

    public void recordFailedLogin(String email) {
        String norm = email.toLowerCase().trim();
        String failKey = "login:fail:" + norm;
        Long fails = redisTemplate.opsForValue().increment(failKey);
        if (fails != null && fails == 1L) {
            redisTemplate.expire(failKey, loginLockoutMinutes, TimeUnit.MINUTES);
        }
        if (fails != null && fails >= maxLoginAttempts) {
            redisTemplate.opsForValue().set("login:lock:" + norm, "1", loginLockoutMinutes, TimeUnit.MINUTES);
            redisTemplate.delete(failKey);
        }
    }

    public void clearFailedLogins(String email) {
        redisTemplate.delete("login:fail:" + email.toLowerCase().trim());
    }
}
