package com.example.hotelbooking.event;

import com.example.hotelbooking.enums.NotificationTypeEnum;

public record NotificationDispatchedEvent(
        Long notificationId,
        Long userId,
        NotificationTypeEnum type,
        String title,
        String body) {
}
