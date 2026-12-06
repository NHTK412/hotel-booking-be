package com.example.hotelbooking.logging;

import java.util.regex.Pattern;

public final class PiiMaskingUtil {

    private static final Pattern EMAIL_PATTERN =
            Pattern.compile("([a-zA-Z0-9._%+-]{1,2})[a-zA-Z0-9._%+-]*(@[a-zA-Z0-9.-]+\\.[a-zA-Z]{2,})");
    private static final Pattern PHONE_PATTERN =
            Pattern.compile("(?<!\\d)((?:\\+84|0)[35789]\\d)(\\d{4})(\\d{3})(?!\\d)");
    private static final Pattern BEARER_JWT_PATTERN =
            Pattern.compile("(Bearer\\s+)[A-Za-z0-9\\-_]+\\.[A-Za-z0-9\\-_]+\\.[A-Za-z0-9\\-_]+", Pattern.CASE_INSENSITIVE);
    private static final Pattern PASSWORD_KV_PATTERN =
            Pattern.compile("(?i)(password|passwd|secret|token)(\\s*[:=]\\s*\"?)([^\"\\s,&}]+)(\"?)");
    private static final Pattern OTP_KV_PATTERN =
            Pattern.compile("(?i)(otp|otpCode)(\\s*[:=]\\s*\"?)(\\d{4,8})(\"?)");

    private PiiMaskingUtil() {
    }

    public static String mask(String input) {
        if (input == null || input.isEmpty()) {
            return input;
        }
        String masked = input;
        masked = BEARER_JWT_PATTERN.matcher(masked).replaceAll("$1***");
        masked = PASSWORD_KV_PATTERN.matcher(masked).replaceAll("$1$2***$4");
        masked = OTP_KV_PATTERN.matcher(masked).replaceAll("$1$2******$4");
        masked = EMAIL_PATTERN.matcher(masked).replaceAll("$1***$2");
        masked = PHONE_PATTERN.matcher(masked).replaceAll("$1****$3");
        return masked;
    }
}
