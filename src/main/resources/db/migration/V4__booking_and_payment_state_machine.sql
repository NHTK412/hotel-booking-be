-- =====================================================================================
-- Hotel Booking v2.0 — Flyway V4: Chuẩn hóa Booking (7 trạng thái) & Payment State Machine
-- Migrate PENDING -> CONFIRMED, bổ sung EXPIRED, NO_SHOW, REFUND_PENDING, REFUNDED
-- =====================================================================================

ALTER TABLE `bookings`
    MODIFY COLUMN `status` ENUM('WAITING_FOR_PAYMENT', 'PENDING', 'CONFIRMED', 'CHECKED_IN', 'CHECKED_OUT', 'EXPIRED', 'CANCELED', 'NO_SHOW') NOT NULL;

UPDATE `bookings`
SET `status` = 'CONFIRMED'
WHERE `status` = 'PENDING';

ALTER TABLE `bookings`
    MODIFY COLUMN `status` ENUM('WAITING_FOR_PAYMENT', 'CONFIRMED', 'CHECKED_IN', 'CHECKED_OUT', 'EXPIRED', 'CANCELED', 'NO_SHOW') NOT NULL;

ALTER TABLE `payments`
    MODIFY COLUMN `status` ENUM('PENDING', 'SUCCESS', 'FAILED', 'REFUND_PENDING', 'REFUNDED') NOT NULL;
