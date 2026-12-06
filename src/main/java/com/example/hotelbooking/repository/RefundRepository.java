package com.example.hotelbooking.repository;

import java.util.Optional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import com.example.hotelbooking.enums.RefundStatusEnum;
import com.example.hotelbooking.model.Refund;

@Repository
public interface RefundRepository extends JpaRepository<Refund, Long> {

    Optional<Refund> findFirstByBooking_BookingIdOrderByCreatedAtDesc(Long bookingId);

    Page<Refund> findByStatus(RefundStatusEnum status, Pageable pageable);

    Page<Refund> findByBooking_Room_RoomType_Accommodation_AccommodationId(Long accommodationId, Pageable pageable);
}
