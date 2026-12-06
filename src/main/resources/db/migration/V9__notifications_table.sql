-- =====================================================================================
-- Hotel Booking v2.0 — Flyway V9: Module Notification History (notifications)
-- =====================================================================================

CREATE TABLE IF NOT EXISTS `notifications` (
    `notification_id` BIGINT NOT NULL AUTO_INCREMENT,
    `user_id` BIGINT NOT NULL,
    `type` ENUM(
        'BOOKING_CREATED',
        'BOOKING_CONFIRMED',
        'BOOKING_EXPIRED',
        'BOOKING_CANCELED',
        'CHECKIN_REMINDER',
        'REFUND_REQUESTED',
        'REFUND_COMPLETED',
        'LATE_PAYMENT_ALERT',
        'SYSTEM'
    ) NOT NULL,
    `title` VARCHAR(255) NOT NULL,
    `body` TEXT NOT NULL,
    `reference_type` VARCHAR(50) NULL,
    `reference_id` BIGINT NULL,
    `is_read` BIT(1) NOT NULL DEFAULT b'0',
    `read_at` DATETIME(6) NULL,
    `created_at` DATETIME(6) NOT NULL,
    PRIMARY KEY (`notification_id`),
    INDEX `idx_notifications_user_unread` (`user_id`, `is_read`, `created_at`),
    CONSTRAINT `fk_notification_user` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
