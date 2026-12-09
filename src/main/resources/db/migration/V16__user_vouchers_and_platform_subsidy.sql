-- =====================================================================================
-- Hotel Booking v2.0 — Flyway V16: Ví Voucher (user_vouchers) & Trợ giá mã sàn (PLATFORM_SUBSIDY)
-- =====================================================================================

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
        'WALKIN_VNPAY_CREDIT',
        'PLATFORM_SUBSIDY'
    ) NOT NULL;

CREATE TABLE IF NOT EXISTS `user_vouchers` (
    `user_voucher_id` BIGINT NOT NULL AUTO_INCREMENT,
    `user_id` BIGINT NOT NULL,
    `voucher_id` BIGINT NOT NULL,
    `source` ENUM('CLAIMED', 'GIFTED') NOT NULL DEFAULT 'CLAIMED',
    `saved_at` DATETIME(6) NOT NULL,
    PRIMARY KEY (`user_voucher_id`),
    UNIQUE KEY `uk_user_vouchers_user_voucher` (`user_id`, `voucher_id`),
    INDEX `idx_user_vouchers_user_saved` (`user_id`, `saved_at` DESC),
    INDEX `idx_user_vouchers_voucher` (`voucher_id`),
    CONSTRAINT `fk_user_voucher_user` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`),
    CONSTRAINT `fk_user_voucher_voucher` FOREIGN KEY (`voucher_id`) REFERENCES `vouchers` (`voucher_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
