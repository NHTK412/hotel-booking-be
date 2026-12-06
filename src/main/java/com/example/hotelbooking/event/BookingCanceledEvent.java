package com.example.hotelbooking.event;

import java.math.BigDecimal;

public record BookingCanceledEvent(
        Long bookingId,
        Long userId,
        boolean canceledByHost,
        int refundPercent,
        BigDecimal refundAmount,
        String reason) {
}
