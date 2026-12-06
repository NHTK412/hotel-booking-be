package com.example.hotelbooking.event;

import java.math.BigDecimal;

public record VoucherRedeemedEvent(
        Long voucherId,
        String voucherCode,
        Long bookingId,
        Long userId,
        BigDecimal discountAmount) {
}
