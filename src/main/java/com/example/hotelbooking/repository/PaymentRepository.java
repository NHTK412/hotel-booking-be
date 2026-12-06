package com.example.hotelbooking.repository;

import java.time.LocalDateTime;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.example.hotelbooking.enums.ProviderEnum;
import com.example.hotelbooking.model.Payment;

import jakarta.persistence.LockModeType;

@Repository
public interface PaymentRepository extends JpaRepository<Payment, Long> {

    Optional<Payment> findByProviderAndProviderTransId(ProviderEnum provider, String providerTransId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM Payment p WHERE p.provider = :provider AND p.providerTransId = :providerTransId")
    Optional<Payment> findByProviderAndProviderTransIdForUpdate(
            @Param("provider") ProviderEnum provider,
            @Param("providerTransId") String providerTransId);

    Optional<Payment> findFirstByBooking_BookingIdAndIdempotencyKeyAndCreateAtAfterOrderByCreateAtDesc(
            Long bookingId, String idempotencyKey, LocalDateTime after);
}
