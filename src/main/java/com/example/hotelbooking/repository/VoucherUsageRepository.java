package com.example.hotelbooking.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import com.example.hotelbooking.enums.VoucherUsageStatusEnum;
import com.example.hotelbooking.model.VoucherUsage;

@Repository
public interface VoucherUsageRepository extends JpaRepository<VoucherUsage, Long> {

    long countByVoucher_VoucherIdAndUser_IdAndStatus(
            Long voucherId, Long userId, VoucherUsageStatusEnum status);

    Optional<VoucherUsage> findByBooking_BookingIdAndStatus(
            Long bookingId, VoucherUsageStatusEnum status);

    Optional<VoucherUsage> findByBooking_BookingId(Long bookingId);
}
