-- Hotel Booking v2.0 — Flyway V14: Hệ thống Ví Nội Bộ (Double-Entry Ledger), Rút Tiền 2 Bước & Cấu Hình Hoa Hồng Động
-- Task: HBV2-46 / HBV2-47 (Sprint 7)

CREATE TABLE IF NOT EXISTS `wallets` (
    `wallet_id` BIGINT NOT NULL AUTO_INCREMENT,
    `owner_type` ENUM('CUSTOMER', 'ACCOMMODATION', 'PLATFORM') NOT NULL,
    `owner_id` BIGINT NOT NULL,
    `available_balance` DECIMAL(15,2) NOT NULL DEFAULT 0.00,
    `pending_balance` DECIMAL(15,2) NOT NULL DEFAULT 0.00,
    `locked_balance` DECIMAL(15,2) NOT NULL DEFAULT 0.00,
    `currency` VARCHAR(10) NOT NULL DEFAULT 'VND',
    `status` ENUM('ACTIVE', 'FROZEN') NOT NULL DEFAULT 'ACTIVE',
    `version` BIGINT NOT NULL DEFAULT 0,
    `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (`wallet_id`),
    CONSTRAINT `uk_wallet_owner` UNIQUE (`owner_type`, `owner_id`),
    CONSTRAINT `chk_wallet_balances_non_negative` CHECK (`available_balance` >= 0 AND `pending_balance` >= 0 AND `locked_balance` >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `wallet_transactions` (
    `transaction_id` BIGINT NOT NULL AUTO_INCREMENT,
    `wallet_id` BIGINT NOT NULL,
    `type` ENUM(
        'ESCROW_HOLD',
        'ESCROW_RELEASE',
        'COMMISSION_DEDUCT',
        'BOOKING_PAYMENT',
        'REFUND_CREDIT',
        'WITHDRAWAL_LOCK',
        'WITHDRAWAL_COMPLETE',
        'WITHDRAWAL_REJECT_UNLOCK'
    ) NOT NULL,
    `direction` ENUM('CREDIT', 'DEBIT') NOT NULL,
    `amount` DECIMAL(15,2) NOT NULL,
    `balance_before` DECIMAL(15,2) NOT NULL,
    `balance_after` DECIMAL(15,2) NOT NULL,
    `reference_type` ENUM('BOOKING', 'PAYMENT', 'REFUND', 'WITHDRAWAL') NOT NULL,
    `reference_id` BIGINT NOT NULL,
    `idempotency_key` VARCHAR(128) NOT NULL,
    `description` VARCHAR(500) NULL,
    `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`transaction_id`),
    CONSTRAINT `uk_wallet_tx_idempotency` UNIQUE (`idempotency_key`),
    CONSTRAINT `fk_wallet_tx_wallet` FOREIGN KEY (`wallet_id`) REFERENCES `wallets` (`wallet_id`),
    CONSTRAINT `chk_wallet_tx_amount` CHECK (`amount` >= 0),
    INDEX `idx_wallet_tx_wallet_created` (`wallet_id`, `created_at` DESC),
    INDEX `idx_wallet_tx_ref` (`reference_type`, `reference_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `withdrawal_requests` (
    `withdrawal_id` BIGINT NOT NULL AUTO_INCREMENT,
    `wallet_id` BIGINT NOT NULL,
    `requested_by_user_id` BIGINT NOT NULL,
    `amount` DECIMAL(15,2) NOT NULL,
    `bank_name` VARCHAR(100) NOT NULL,
    `bank_account_number` VARCHAR(50) NOT NULL,
    `bank_account_name` VARCHAR(150) NOT NULL,
    `status` ENUM('PENDING', 'APPROVED', 'REJECTED') NOT NULL DEFAULT 'PENDING',
    `admin_note` VARCHAR(500) NULL,
    `proof_image_url` VARCHAR(1000) NULL,
    `processed_by` BIGINT NULL,
    `processed_at` DATETIME NULL,
    `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (`withdrawal_id`),
    CONSTRAINT `fk_withdrawal_wallet` FOREIGN KEY (`wallet_id`) REFERENCES `wallets` (`wallet_id`),
    CONSTRAINT `chk_withdrawal_amount` CHECK (`amount` > 0),
    INDEX `idx_withdrawal_status_created` (`status`, `created_at` DESC),
    INDEX `idx_withdrawal_wallet_created` (`wallet_id`, `created_at` DESC)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `system_settings` (
    `setting_key` VARCHAR(100) NOT NULL,
    `setting_value` VARCHAR(500) NOT NULL,
    `description` VARCHAR(500) NULL,
    `updated_by` BIGINT NULL,
    `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (`setting_key`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

INSERT IGNORE INTO `system_settings` (`setting_key`, `setting_value`, `description`)
VALUES ('PLATFORM_COMMISSION_PERCENT', '10', 'Tỷ lệ phần trăm hoa hồng sàn khấu trừ khi quyết toán đơn đặt phòng trực tuyến (%)');
