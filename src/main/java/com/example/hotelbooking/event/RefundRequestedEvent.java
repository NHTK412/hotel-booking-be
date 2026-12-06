package com.example.hotelbooking.event;

import java.math.BigDecimal;

public record RefundRequestedEvent(
        Long refundId,
        Long bookingId,
        Long paymentId,
        BigDecimal amount,
        String reason) {
}
