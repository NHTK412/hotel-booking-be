package com.example.hotelbooking.event;

public record PaymentSucceededEvent(
        Long bookingId,
        Long paymentId,
        String appTransId,
        String customerEmail,
        String customerName,
        String hotelName,
        String hotelAddress,
        String roomTypeName,
        String roomNumber,
        Double amount) {
}
