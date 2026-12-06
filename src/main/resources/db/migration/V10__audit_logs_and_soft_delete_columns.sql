-- =====================================================================================
-- Hotel Booking v2.0 — Flyway V10: Immutable Audit Logs & Soft-Delete Columns
-- =====================================================================================

CREATE TABLE IF NOT EXISTS `audit_logs` (
    `audit_id` BIGINT NOT NULL AUTO_INCREMENT,
    `actor_id` BIGINT NULL,
    `actor_role` VARCHAR(50) NULL,
    `action` VARCHAR(100) NOT NULL,
    `entity_type` VARCHAR(80) NOT NULL,
    `entity_id` VARCHAR(80) NULL,
    `before_state` JSON NULL,
    `after_state` JSON NULL,
    `trace_id` VARCHAR(100) NULL,
    `ip_address` VARCHAR(64) NULL,
    `created_at` DATETIME(6) NOT NULL,
    PRIMARY KEY (`audit_id`),
    INDEX `idx_audit_actor_created` (`actor_id`, `created_at`),
    INDEX `idx_audit_entity` (`entity_type`, `entity_id`),
    INDEX `idx_audit_action_created` (`action`, `created_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

ALTER TABLE `accommodations`
    ADD COLUMN `deleted_at` DATETIME(6) NULL,
    ADD COLUMN `deleted_by` BIGINT NULL;

ALTER TABLE `room_types`
    ADD COLUMN `deleted_at` DATETIME(6) NULL,
    ADD COLUMN `deleted_by` BIGINT NULL;

ALTER TABLE `rooms`
    ADD COLUMN `deleted_at` DATETIME(6) NULL,
    ADD COLUMN `deleted_by` BIGINT NULL;

ALTER TABLE `users`
    ADD COLUMN `deleted_at` DATETIME(6) NULL,
    ADD COLUMN `deleted_by` BIGINT NULL;

ALTER TABLE `accommodation_staff`
    ADD COLUMN `deleted_at` DATETIME(6) NULL,
    ADD COLUMN `deleted_by` BIGINT NULL;
