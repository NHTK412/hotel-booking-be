package com.example.hotelbooking.repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.example.hotelbooking.enums.StatusEnum;
import com.example.hotelbooking.model.Room;

import jakarta.persistence.LockModeType;

@Repository
public interface RoomRepository extends JpaRepository<Room, Long> {

    List<Room> findByRoomType_roomtypeIdAndStatus(Long roomTypeId, StatusEnum status);

    @Query("""
            SELECT DISTINCT r
            FROM Room r
            JOIN r.roomType rt
            WHERE rt.roomtypeId = :roomTypeId
                AND rt.isDeleted = false
                AND rt.status = com.example.hotelbooking.enums.StatusEnum.ACTIVE
                AND r.isDeleted = false
                AND r.status = com.example.hotelbooking.enums.StatusEnum.ACTIVE
                AND NOT EXISTS (
                    SELECT 1
                    FROM Booking b
                    WHERE b.room = r
                        AND b.status != com.example.hotelbooking.enums.BookingStatusEnum.CANCELED
                        AND b.checkInAt < :checkOutAt
                        AND b.checkOutAt > :checkInAt
                )
            """)
    List<Room> findRoomAvailableByRoomTypeId(
            @Param("roomTypeId") Long roomTypeId,
            @Param("checkInAt") LocalDateTime checkInAt,
            @Param("checkOutAt") LocalDateTime checkOutAt);

    @Lock(LockModeType.OPTIMISTIC_FORCE_INCREMENT)
    @Query("SELECT r FROM Room r WHERE r.roomId = :roomId")
    Optional<Room> findByIdWithOptimisticLock(@Param("roomId") Long roomId);

    @Query(nativeQuery = true, value = """
            SELECT r.*
            FROM rooms r
            INNER JOIN room_types rt ON r.roomtype_id = rt.roomtype_id
            INNER JOIN accommodations a ON rt.accommodation_id = a.accommodation_id
            WHERE rt.roomtype_id = :roomTypeId
              AND a.is_deleted = 0
              AND rt.is_deleted = 0
              AND rt.status = 'ACTIVE'
              AND r.is_deleted = 0
              AND r.status = 'ACTIVE'
              AND NOT EXISTS (
                  SELECT 1
                  FROM bookings b
                  WHERE b.room_id = r.room_id
                    AND b.status IN ('WAITING_FOR_PAYMENT', 'CONFIRMED', 'CHECKED_IN')
                    AND b.check_in_at < :checkOutAt
                    AND b.check_out_at > :checkInAt
              )
            ORDER BY r.room_id ASC
            LIMIT 1
            FOR UPDATE OF r SKIP LOCKED
            """)
    Optional<Room> findFirstAvailableRoomForUpdateSkipLocked(
            @Param("roomTypeId") Long roomTypeId,
            @Param("checkInAt") LocalDateTime checkInAt,
            @Param("checkOutAt") LocalDateTime checkOutAt);
}
