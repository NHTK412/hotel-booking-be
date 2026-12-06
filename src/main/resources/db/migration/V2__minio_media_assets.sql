-- =====================================================================================
-- Hotel Booking v2.0 — Flyway V2: MinIO Media Lifecycle (media_assets)
-- Theo dõi vòng đời tệp tin (TEMPORARY / ATTACHED / PENDING_DELETE) thay thế Cloudinary
-- =====================================================================================

CREATE TABLE IF NOT EXISTS `media_assets` (
    `id` BIGINT NOT NULL AUTO_INCREMENT,
    `bucket` VARCHAR(100) NOT NULL,
    `object_key` VARCHAR(500) NOT NULL,
    `content_type` VARCHAR(100) NOT NULL,
    `file_size` BIGINT NOT NULL,
    `status` ENUM('ATTACHED', 'PENDING_DELETE', 'TEMPORARY') NOT NULL,
    `entity_type` VARCHAR(50) NULL,
    `entity_id` BIGINT NULL,
    `uploaded_by` BIGINT NULL,
    `created_at` DATETIME(6) NOT NULL,
    `updated_at` DATETIME(6) NOT NULL,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_media_object_key` (`object_key`),
    INDEX `idx_media_status_created` (`status`, `created_at`),
    INDEX `idx_media_status_updated` (`status`, `updated_at`),
    INDEX `idx_media_entity` (`entity_type`, `entity_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- Chuẩn hóa avatar mặc định cũ 'avt.png' sang objectKey chuẩn trên MinIO
UPDATE `users`
SET `avatar_url` = 'hotel-avatars/defaults/default-avatar.png'
WHERE `avatar_url` IS NULL OR `avatar_url` = '' OR `avatar_url` = 'avt.png';
