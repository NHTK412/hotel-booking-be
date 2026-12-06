-- =====================================================================================
-- Hotel Booking v2.0 — Flyway Baseline Schema (V1)
-- Chuẩn hóa toàn bộ 12 bảng thực thể JPA + 3 bảng phụ trợ/liên kết trên MySQL 8.0
-- Khớp 100% với Hibernate ORM (CamelCaseToUnderscoresNamingStrategy + ddl-auto=validate)
-- =====================================================================================

CREATE TABLE IF NOT EXISTS `users` (
    `id` BIGINT NOT NULL AUTO_INCREMENT,
    `create_at` DATETIME(6) NULL,
    `update_at` DATETIME(6) NULL,
    `name` VARCHAR(255) NOT NULL,
    `email` VARCHAR(255) NULL,
    `phone` VARCHAR(255) NULL,
    `birthday` DATETIME(6) NULL,
    `gender` ENUM('FEMALE', 'MALE', 'OTHER') NULL,
    `address` VARCHAR(255) NULL,
    `avatar_url` VARCHAR(255) NULL,
    `role_user` ENUM('ROLE_ADMIN', 'ROLE_CUSTOMER', 'ROLE_HOST') NOT NULL,
    `status` ENUM('ACTIVE', 'DELETED', 'INACTIVE') NOT NULL,
    `is_active` BIT(1) NOT NULL,
    `is_deleted` BIT(1) NOT NULL,
    PRIMARY KEY (`id`),
    INDEX `idx_user_email` (`email`),
    INDEX `idx_user_role_active` (`role_user`, `is_active`),
    INDEX `idx_user_status_deleted` (`status`, `is_deleted`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `user_auth_provider` (
    `id` BIGINT NOT NULL AUTO_INCREMENT,
    `create_at` DATETIME(6) NULL,
    `update_at` DATETIME(6) NULL,
    `type` ENUM('FACEBOOK', 'GITHUB', 'GOOGLE', 'LOCAL') NOT NULL,
    `provider_user_id` VARCHAR(255) NOT NULL,
    `password` VARCHAR(255) NULL,
    `user_id` BIGINT NOT NULL,
    PRIMARY KEY (`id`),
    INDEX `idx_uap_provider_user_id` (`provider_user_id`),
    INDEX `idx_uap_type_provider_user` (`type`, `provider_user_id`),
    INDEX `idx_uap_user_id` (`user_id`),
    CONSTRAINT `fk_uap_user` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `device` (
    `device_id` BIGINT NOT NULL AUTO_INCREMENT,
    `fcm_token` VARCHAR(255) NULL,
    `device_type` VARCHAR(255) NULL,
    `platform` VARCHAR(255) NULL,
    `user_id` BIGINT NOT NULL,
    PRIMARY KEY (`device_id`),
    INDEX `idx_device_user` (`user_id`),
    INDEX `idx_device_type` (`device_type`),
    CONSTRAINT `fk_device_user` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `locations` (
    `location_id` BIGINT NOT NULL AUTO_INCREMENT,
    `create_at` DATETIME(6) NULL,
    `update_at` DATETIME(6) NULL,
    `province_name` VARCHAR(100) NULL,
    `district_name` VARCHAR(100) NULL,
    `search_vector` TEXT NULL,
    `latitude` DOUBLE PRECISION NULL,
    `longitude` DOUBLE PRECISION NULL,
    `geo_hash` VARCHAR(12) NULL,
    PRIMARY KEY (`location_id`),
    INDEX `idx_location_geohash` (`geo_hash`),
    INDEX `idx_location_district_province` (`district_name`, `province_name`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `accommodations` (
    `accommodation_id` BIGINT NOT NULL AUTO_INCREMENT,
    `create_at` DATETIME(6) NULL,
    `update_at` DATETIME(6) NULL,
    `is_deleted` BIT(1) NOT NULL,
    `accommodation_name` VARCHAR(255) NOT NULL,
    `description` VARCHAR(255) NULL,
    `address` VARCHAR(255) NOT NULL,
    `district` VARCHAR(255) NOT NULL,
    `city` VARCHAR(255) NOT NULL,
    `latitude` DOUBLE NULL,
    `longitude` DOUBLE NULL,
    `image` VARCHAR(255) NULL,
    `type` ENUM('APARTMENT', 'HOMESTAY', 'HOSTEL', 'HOTEL', 'RESORT') NULL,
    `geohash` VARCHAR(12) NULL,
    `location_id` BIGINT NOT NULL,
    PRIMARY KEY (`accommodation_id`),
    INDEX `idx_accommodation_geohash` (`geohash`),
    INDEX `idx_accommodation_location_deleted` (`location_id`, `is_deleted`),
    INDEX `idx_accommodation_type_deleted` (`type`, `is_deleted`),
    CONSTRAINT `fk_accommodation_location` FOREIGN KEY (`location_id`) REFERENCES `locations` (`location_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `accommodations_user_favorites` (
    `accommodation_id` BIGINT NOT NULL,
    `user_id` BIGINT NOT NULL,
    INDEX `idx_fav_accommodation` (`accommodation_id`),
    INDEX `idx_fav_user` (`user_id`),
    CONSTRAINT `fk_fav_accommodation` FOREIGN KEY (`accommodation_id`) REFERENCES `accommodations` (`accommodation_id`),
    CONSTRAINT `fk_fav_user` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `accommodation_staff` (
    `accommodation_staff_id` BIGINT NOT NULL AUTO_INCREMENT,
    `create_at` DATETIME(6) NULL,
    `update_at` DATETIME(6) NULL,
    `role_staff` ENUM('ROLE_MANAGER', 'ROLE_RECEPTIONIST') NOT NULL,
    `status` ENUM('ACTIVE', 'DELETED', 'INACTIVE') NOT NULL,
    `is_deleted` BIT(1) NOT NULL,
    `accommodation_id` BIGINT NULL,
    `user_id` BIGINT NULL,
    PRIMARY KEY (`accommodation_staff_id`),
    INDEX `idx_acc_staff_accommodation` (`accommodation_id`),
    INDEX `idx_acc_staff_user` (`user_id`),
    CONSTRAINT `fk_acc_staff_accommodation` FOREIGN KEY (`accommodation_id`) REFERENCES `accommodations` (`accommodation_id`),
    CONSTRAINT `fk_acc_staff_user` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `room_types` (
    `roomtype_id` BIGINT NOT NULL AUTO_INCREMENT,
    `create_at` DATETIME(6) NULL,
    `update_at` DATETIME(6) NULL,
    `name` VARCHAR(255) NOT NULL,
    `status` ENUM('ACTIVE', 'DELETED', 'INACTIVE') NOT NULL,
    `is_deleted` BIT(1) NOT NULL,
    `star` INT NULL,
    `price` DOUBLE NOT NULL,
    `discount` DOUBLE NULL,
    `capacity` INT NOT NULL,
    `bedroom` INT NOT NULL,
    `description` TEXT NULL,
    `image` VARCHAR(255) NULL,
    `accommodation_id` BIGINT NOT NULL,
    PRIMARY KEY (`roomtype_id`),
    INDEX `idx_roomtype_accommodation_deleted` (`accommodation_id`, `is_deleted`),
    INDEX `idx_roomtype_capacity_bedroom` (`capacity`, `bedroom`),
    INDEX `idx_roomtype_status_deleted` (`status`, `is_deleted`),
    CONSTRAINT `fk_roomtype_accommodation` FOREIGN KEY (`accommodation_id`) REFERENCES `accommodations` (`accommodation_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `room_images_preview` (
    `roomtype_id` BIGINT NOT NULL,
    `image_preview` VARCHAR(255) NULL,
    INDEX `idx_room_img_roomtype` (`roomtype_id`),
    CONSTRAINT `fk_room_img_roomtype` FOREIGN KEY (`roomtype_id`) REFERENCES `room_types` (`roomtype_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `room_amenities` (
    `roomtype_id` BIGINT NOT NULL,
    `amenity` ENUM('AIR_CONDITIONING', 'BREAKFAST_INCLUDED', 'GYM', 'MINI_BAR', 'PARKING', 'ROOM_SERVICE', 'SPA', 'SWIMMING_POOL', 'TV', 'WIFI') NULL,
    INDEX `idx_room_amenity_roomtype` (`roomtype_id`),
    CONSTRAINT `fk_room_amenity_roomtype` FOREIGN KEY (`roomtype_id`) REFERENCES `room_types` (`roomtype_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `rooms` (
    `room_id` BIGINT NOT NULL AUTO_INCREMENT,
    `create_at` DATETIME(6) NULL,
    `update_at` DATETIME(6) NULL,
    `name` VARCHAR(255) NOT NULL,
    `status` ENUM('ACTIVE', 'DELETED', 'INACTIVE') NOT NULL,
    `is_deleted` BIT(1) NOT NULL,
    `version` BIGINT NULL,
    `roomtype_id` BIGINT NOT NULL,
    PRIMARY KEY (`room_id`),
    INDEX `idx_room_roomtype_status` (`roomtype_id`, `status`, `is_deleted`),
    CONSTRAINT `fk_room_roomtype` FOREIGN KEY (`roomtype_id`) REFERENCES `room_types` (`roomtype_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `bookings` (
    `booking_id` BIGINT NOT NULL AUTO_INCREMENT,
    `create_at` DATETIME(6) NULL,
    `update_at` DATETIME(6) NULL,
    `check_in_at` DATETIME(6) NOT NULL,
    `check_out_at` DATETIME(6) NOT NULL,
    `original_price` DOUBLE NOT NULL,
    `discounted_price` DOUBLE NULL,
    `final_price` DOUBLE NOT NULL,
    `status` ENUM('CANCELED', 'CHECKED_IN', 'CHECKED_OUT', 'PENDING', 'WAITING_FOR_PAYMENT') NOT NULL,
    `customer_name` VARCHAR(255) NOT NULL,
    `customer_phone` VARCHAR(255) NOT NULL,
    `customer_email` VARCHAR(255) NOT NULL,
    `expired_at` DATETIME(6) NULL,
    `user_id` BIGINT NOT NULL,
    `room_id` BIGINT NOT NULL,
    PRIMARY KEY (`booking_id`),
    INDEX `idx_booking_room_status_dates` (`room_id`, `status`, `check_in_at`, `check_out_at`),
    INDEX `idx_booking_user_status` (`user_id`, `status`),
    INDEX `idx_booking_status_expired` (`status`, `expired_at`),
    INDEX `idx_booking_dates` (`check_in_at`, `check_out_at`),
    CONSTRAINT `fk_booking_user` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`),
    CONSTRAINT `fk_booking_room` FOREIGN KEY (`room_id`) REFERENCES `rooms` (`room_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `payments` (
    `payment_id` BIGINT NOT NULL AUTO_INCREMENT,
    `create_at` DATETIME(6) NULL,
    `update_at` DATETIME(6) NULL,
    `booking_id` BIGINT NOT NULL,
    `provider` ENUM('PAYPAL', 'VNPAY', 'ZALOPAY') NOT NULL,
    `provider_trans_id` VARCHAR(255) NOT NULL,
    `amount` DOUBLE NOT NULL,
    `status` ENUM('FAILED', 'PENDING', 'SUCCESS') NOT NULL,
    `raw_callback_data` TEXT NULL,
    PRIMARY KEY (`payment_id`),
    INDEX `idx_payment_provider_trans` (`provider`, `provider_trans_id`),
    INDEX `idx_payment_booking` (`booking_id`),
    CONSTRAINT `fk_payment_booking` FOREIGN KEY (`booking_id`) REFERENCES `bookings` (`booking_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `reviews` (
    `review_id` BIGINT NOT NULL AUTO_INCREMENT,
    `create_at` DATETIME(6) NULL,
    `update_at` DATETIME(6) NULL,
    `rating` INT NOT NULL,
    `comment` VARCHAR(2000) NULL,
    `user_id` BIGINT NOT NULL,
    `booking_id` BIGINT NOT NULL,
    `roomtype_id` BIGINT NOT NULL,
    PRIMARY KEY (`review_id`),
    UNIQUE KEY `uk_review_booking` (`booking_id`),
    INDEX `idx_review_roomtype_created` (`roomtype_id`, `create_at`),
    INDEX `idx_review_booking` (`booking_id`),
    INDEX `idx_review_user` (`user_id`),
    CONSTRAINT `fk_review_user` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`),
    CONSTRAINT `fk_review_booking` FOREIGN KEY (`booking_id`) REFERENCES `bookings` (`booking_id`),
    CONSTRAINT `fk_review_roomtype` FOREIGN KEY (`roomtype_id`) REFERENCES `room_types` (`roomtype_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `uploaded_file` (
    `id` BIGINT NOT NULL AUTO_INCREMENT,
    `file_url` VARCHAR(255) NOT NULL,
    `public_id` VARCHAR(255) NOT NULL,
    `file_type` VARCHAR(255) NOT NULL,
    `expire_at` BIGINT NOT NULL,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_uploaded_file_url` (`file_url`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
