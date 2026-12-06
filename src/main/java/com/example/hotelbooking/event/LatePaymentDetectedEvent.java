package com.example.hotelbooking.event;

import java.math.BigDecimal;

public record LatePaymentDetectedEvent(
        Long bookingId,
        Long paymentId,
        String appTransId,
        BigDecimal amount) {
}
