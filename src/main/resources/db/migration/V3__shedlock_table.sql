-- =====================================================================================
-- Hotel Booking v2.0 — Flyway V3: ShedLock Distributed Scheduler Lock Table
-- Đảm bảo các @Scheduled job chỉ chạy trên 1 instance tại một thời điểm
-- =====================================================================================

CREATE TABLE IF NOT EXISTS `shedlock` (
    `name` VARCHAR(64) NOT NULL,
    `lock_until` TIMESTAMP(3) NOT NULL,
    `locked_at` TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    `locked_by` VARCHAR(255) NOT NULL,
    PRIMARY KEY (`name`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
