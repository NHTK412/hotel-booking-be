-- Hotel Booking v2.0 — Flyway V15: Đặt phòng tại quầy (Walk-in PMS-lite) & Phản hồi QR Nội bộ (Phương án A)
-- Task: HBV2-55 / HBV2-56 / HBV2-59 / HBV2-60 (Sprint 8)

ALTER TABLE `bookings`
    MODIFY COLUMN `user_id` BIGINT NULL,
    MODIFY COLUMN `customer_email` VARCHAR(255) NULL,
    ADD COLUMN `booking_source` ENUM('ONLINE', 'WALK_IN') NOT NULL DEFAULT 'ONLINE',
    ADD COLUMN `created_by_user_id` BIGINT NULL,
    ADD COLUMN `actual_check_in_at` DATETIME(6) NULL,
    ADD COLUMN `actual_check_out_at` DATETIME(6) NULL,
    ADD INDEX `idx_booking_source` (`booking_source`);

ALTER TABLE `wallet_transactions`
    MODIFY COLUMN `type` ENUM(
        'ESCROW_HOLD',
        'ESCROW_RELEASE',
        'COMMISSION_DEDUCT',
        'BOOKING_PAYMENT',
        'REFUND_CREDIT',
        'WITHDRAWAL_LOCK',
        'WITHDRAWAL_COMPLETE',
        'WITHDRAWAL_REJECT_UNLOCK',
        'WALKIN_VNPAY_CREDIT'
    ) NOT NULL;

CREATE TABLE IF NOT EXISTS `feedback_qr_tokens` (
    `token_id` BIGINT NOT NULL AUTO_INCREMENT,
    `jti` VARCHAR(64) NOT NULL,
    `booking_id` BIGINT NOT NULL,
    `accommodation_id` BIGINT NOT NULL,
    `expires_at` DATETIME NOT NULL,
    `used_at` DATETIME NULL,
    `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`token_id`),
    CONSTRAINT `uk_feedback_qr_jti` UNIQUE (`jti`),
    CONSTRAINT `uk_feedback_qr_booking` UNIQUE (`booking_id`),
    CONSTRAINT `fk_feedback_qr_booking` FOREIGN KEY (`booking_id`) REFERENCES `bookings` (`booking_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `guest_feedbacks` (
    `feedback_id` BIGINT NOT NULL AUTO_INCREMENT,
    `booking_id` BIGINT NOT NULL,
    `accommodation_id` BIGINT NOT NULL,
    `room_type_id` BIGINT NOT NULL,
    `rating` INT NOT NULL,
    `comment` TEXT NULL,
    `customer_name` VARCHAR(150) NULL,
    `submitted_ip` VARCHAR(64) NULL,
    `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`feedback_id`),
    CONSTRAINT `uk_guest_feedback_booking` UNIQUE (`booking_id`),
    CONSTRAINT `fk_guest_feedback_booking` FOREIGN KEY (`booking_id`) REFERENCES `bookings` (`booking_id`),
    CONSTRAINT `chk_guest_feedback_rating` CHECK (`rating` BETWEEN 1 AND 5),
    INDEX `idx_guest_feedback_acc_created` (`accommodation_id`, `created_at` DESC)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
