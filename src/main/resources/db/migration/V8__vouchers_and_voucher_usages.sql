-- =====================================================================================
-- Hotel Booking v2.0 — Flyway V8: Module Voucher & Khuyến Mãi (vouchers, voucher_usages)
-- =====================================================================================

CREATE TABLE IF NOT EXISTS `vouchers` (
    `voucher_id` BIGINT NOT NULL AUTO_INCREMENT,
    `code` VARCHAR(50) NOT NULL,
    `scope` ENUM('PLATFORM', 'ACCOMMODATION') NOT NULL,
    `accommodation_id` BIGINT NULL,
    `discount_type` ENUM('PERCENTAGE', 'FIXED_AMOUNT') NOT NULL,
    `discount_value` DECIMAL(19, 2) NOT NULL,
    `max_discount_amount` DECIMAL(19, 2) NULL,
    `min_order_value` DECIMAL(19, 2) NOT NULL DEFAULT 0.00,
    `total_quota` INT NOT NULL,
    `used_count` INT NOT NULL DEFAULT 0,
    `max_usage_per_user` INT NOT NULL DEFAULT 1,
    `start_at` DATETIME(6) NOT NULL,
    `end_at` DATETIME(6) NOT NULL,
    `status` ENUM('ACTIVE', 'INACTIVE') NOT NULL DEFAULT 'ACTIVE',
    `is_deleted` BIT(1) NOT NULL DEFAULT b'0',
    `deleted_at` DATETIME(6) NULL,
    `created_at` DATETIME(6) NOT NULL,
    `updated_at` DATETIME(6) NULL,
    PRIMARY KEY (`voucher_id`),
    UNIQUE KEY `uk_vouchers_code` (`code`),
    INDEX `idx_voucher_scope_status` (`scope`, `status`, `is_deleted`),
    INDEX `idx_voucher_accommodation` (`accommodation_id`),
    CONSTRAINT `fk_voucher_accommodation` FOREIGN KEY (`accommodation_id`) REFERENCES `accommodations` (`accommodation_id`),
    CONSTRAINT `chk_voucher_discount_value` CHECK (`discount_value` > 0),
    CONSTRAINT `chk_voucher_total_quota` CHECK (`total_quota` > 0),
    CONSTRAINT `chk_voucher_used_count` CHECK (`used_count` >= 0),
    CONSTRAINT `chk_voucher_max_usage_per_user` CHECK (`max_usage_per_user` > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `voucher_usages` (
    `voucher_usage_id` BIGINT NOT NULL AUTO_INCREMENT,
    `voucher_id` BIGINT NOT NULL,
    `booking_id` BIGINT NOT NULL,
    `user_id` BIGINT NOT NULL,
    `discount_amount` DECIMAL(19, 2) NOT NULL,
    `status` ENUM('APPLIED', 'RELEASED') NOT NULL DEFAULT 'APPLIED',
    `created_at` DATETIME(6) NOT NULL,
    `released_at` DATETIME(6) NULL,
    PRIMARY KEY (`voucher_usage_id`),
    UNIQUE KEY `uk_voucher_usages_booking` (`booking_id`),
    INDEX `idx_voucher_usage_voucher_user` (`voucher_id`, `user_id`, `status`),
    CONSTRAINT `fk_voucher_usage_voucher` FOREIGN KEY (`voucher_id`) REFERENCES `vouchers` (`voucher_id`),
    CONSTRAINT `fk_voucher_usage_booking` FOREIGN KEY (`booking_id`) REFERENCES `bookings` (`booking_id`),
    CONSTRAINT `fk_voucher_usage_user` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
