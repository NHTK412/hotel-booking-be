-- Hotel Booking v2.0 — Flyway V13: Mở rộng ProviderEnum (VNPAY, WALLET, CASH) và độ dài order_url cho URL thanh toán VNPay
-- Task: HBV2-39 / HBV2-40 (Sprint 6)

ALTER TABLE `payments`
    MODIFY COLUMN `provider` ENUM('PAYPAL', 'VNPAY', 'ZALOPAY', 'WALLET', 'CASH') NOT NULL,
    MODIFY COLUMN `order_url` VARCHAR(2048) NULL;
