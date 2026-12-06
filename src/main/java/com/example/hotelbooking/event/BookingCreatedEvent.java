package com.example.hotelbooking.event;

public record BookingCreatedEvent(
        Long bookingId,
        Long userId,
        String accommodationName,
        String roomTypeName,
        Double finalPrice) {
}
