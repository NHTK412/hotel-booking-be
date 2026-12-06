package com.example.hotelbooking.event;

import com.example.hotelbooking.enums.ProviderEnum;

public record PaymentGatewayUnavailableEvent(
        Long bookingId,
        ProviderEnum provider,
        String reason) {
}
