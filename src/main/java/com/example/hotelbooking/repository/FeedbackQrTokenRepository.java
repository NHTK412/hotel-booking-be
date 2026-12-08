package com.example.hotelbooking.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.example.hotelbooking.model.FeedbackQrToken;

import jakarta.persistence.LockModeType;

@Repository
public interface FeedbackQrTokenRepository extends JpaRepository<FeedbackQrToken, Long> {

    Optional<FeedbackQrToken> findByBooking_BookingId(Long bookingId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT t FROM FeedbackQrToken t WHERE t.jti = :jti")
    Optional<FeedbackQrToken> findByJtiForUpdate(@Param("jti") String jti);
}
