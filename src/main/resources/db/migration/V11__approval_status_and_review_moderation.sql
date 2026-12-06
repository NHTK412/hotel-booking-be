-- =====================================================================================
-- Hotel Booking v2.0 — Flyway V11: Accommodation Approval Status & Review Moderation
-- =====================================================================================

ALTER TABLE `accommodations`
    ADD COLUMN `approval_status` ENUM('PENDING', 'APPROVED', 'REJECTED', 'SUSPENDED') NOT NULL DEFAULT 'APPROVED',
    ADD COLUMN `approval_reason` VARCHAR(500) NULL;

ALTER TABLE `reviews`
    ADD COLUMN `is_hidden` BIT(1) NOT NULL DEFAULT b'0',
    ADD COLUMN `moderation_reason` VARCHAR(500) NULL,
    ADD COLUMN `moderated_by` BIGINT NULL,
    ADD COLUMN `moderated_at` DATETIME(6) NULL;
