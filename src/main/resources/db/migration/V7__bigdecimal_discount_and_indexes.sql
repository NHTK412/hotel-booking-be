-- =====================================================================================
-- Hotel Booking v2.0 — Flyway V7: BigDecimal Precision, Discount 0-100% & Indexes
-- =====================================================================================

ALTER TABLE `room_types`
    ADD CONSTRAINT `chk_roomtype_discount_range` CHECK (`discount` IS NULL OR (`discount` >= 0 AND `discount` <= 100));

ALTER TABLE `bookings`
    ADD CONSTRAINT `chk_booking_final_price_non_negative` CHECK (`final_price` >= 0);

CREATE INDEX `idx_roomtype_price_status` ON `room_types` (`price`, `status`, `is_deleted`);
CREATE INDEX `idx_booking_checkin_status` ON `bookings` (`check_in_at`, `status`);
