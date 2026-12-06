package com.example.hotelbooking.event;

import java.math.BigDecimal;

public record RefundCompletedEvent(
        Long refundId,
        Long bookingId,
        Long processedBy,
        BigDecimal amount) {
}
