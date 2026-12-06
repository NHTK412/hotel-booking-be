-- =====================================================================================
-- Hotel Booking v2.0 — Flyway V6: Payment Idempotency & Unique Provider Transaction
-- =====================================================================================

ALTER TABLE `payments`
    ADD COLUMN `idempotency_key` VARCHAR(128) NULL,
    ADD COLUMN `order_url` VARCHAR(1000) NULL;

ALTER TABLE `payments`
    ADD CONSTRAINT `uk_payment_provider_trans` UNIQUE (`provider`, `provider_trans_id`);

CREATE INDEX `idx_payment_idempotency` ON `payments` (`booking_id`, `idempotency_key`, `create_at`);
