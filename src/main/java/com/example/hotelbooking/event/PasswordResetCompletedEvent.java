package com.example.hotelbooking.event;

public record PasswordResetCompletedEvent(
        Long userId,
        String email) {
}
