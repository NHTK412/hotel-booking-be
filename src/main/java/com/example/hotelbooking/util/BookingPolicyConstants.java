package com.example.hotelbooking.util;

import java.time.ZoneId;

public final class BookingPolicyConstants {

    public static final String SYSTEM_TIMEZONE = "Asia/Ho_Chi_Minh";
    public static final ZoneId SYSTEM_ZONE_ID = ZoneId.of(SYSTEM_TIMEZONE);

    public static final int STANDARD_CHECKIN_HOUR = 14;
    public static final int STANDARD_CHECKOUT_HOUR = 12;

    public static final int BOOKING_HOLD_TIMEOUT_MINUTES = 15;
    public static final int NO_SHOW_GRACE_HOURS = 6;
    public static final int MIN_BOOKING_NIGHTS = 1;
    public static final int MAX_BOOKING_NIGHTS = 30;
    public static final int MAX_ADVANCE_BOOKING_DAYS = 365;

    private BookingPolicyConstants() {
    }
}
