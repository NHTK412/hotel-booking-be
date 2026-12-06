package com.example.hotelbooking.event;

public record VoucherReleasedEvent(
        Long voucherId,
        String voucherCode,
        Long bookingId,
        Long userId,
        String reason) {
}
