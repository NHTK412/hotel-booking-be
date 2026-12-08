package com.example.hotelbooking.repository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.example.hotelbooking.model.GuestFeedback;

@Repository
public interface GuestFeedbackRepository extends JpaRepository<GuestFeedback, Long> {

    boolean existsByBooking_BookingId(Long bookingId);

    Page<GuestFeedback> findByAccommodationIdOrderByCreatedAtDesc(Long accommodationId, Pageable pageable);

    Page<GuestFeedback> findAllByOrderByCreatedAtDesc(Pageable pageable);

    @Query("SELECT COALESCE(AVG(f.rating), 0) FROM GuestFeedback f WHERE f.accommodationId = :accommodationId")
    Double averageRatingByAccommodationId(@Param("accommodationId") Long accommodationId);

    long countByAccommodationId(Long accommodationId);
}
