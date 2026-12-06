package com.example.hotelbooking.event;

public record BookingExpiredEvent(
        Long bookingId,
        Long userId,
        String accommodationName) {
}
