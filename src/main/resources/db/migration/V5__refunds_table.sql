-- =====================================================================================
-- Hotel Booking v2.0 — Flyway V5: Module Hoàn Tiền (refunds) & Tiered Refund Policy
-- =====================================================================================

CREATE TABLE IF NOT EXISTS `refunds` (
    `refund_id` BIGINT NOT NULL AUTO_INCREMENT,
    `booking_id` BIGINT NOT NULL,
    `payment_id` BIGINT NULL,
    `amount` DECIMAL(19, 2) NOT NULL,
    `refund_percent` INT NOT NULL,
    `reason` VARCHAR(500) NULL,
    `status` ENUM('PENDING', 'APPROVED', 'REJECTED', 'COMPLETED') NOT NULL,
    `processed_by` BIGINT NULL,
    `processed_at` DATETIME(6) NULL,
    `created_at` DATETIME(6) NOT NULL,
    PRIMARY KEY (`refund_id`),
    INDEX `idx_refund_booking` (`booking_id`),
    INDEX `idx_refund_status` (`status`),
    CONSTRAINT `fk_refund_booking` FOREIGN KEY (`booking_id`) REFERENCES `bookings` (`booking_id`),
    CONSTRAINT `fk_refund_payment` FOREIGN KEY (`payment_id`) REFERENCES `payments` (`payment_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
