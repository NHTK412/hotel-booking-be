package com.example.hotelbooking.event;

public record OtpRequestedEvent(
        String email,
        String otpCode,
        String purpose) {
}
