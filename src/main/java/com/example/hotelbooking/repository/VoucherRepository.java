package com.example.hotelbooking.repository;

import java.time.LocalDateTime;
import java.util.Optional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.example.hotelbooking.model.Voucher;

import jakarta.persistence.LockModeType;

@Repository
public interface VoucherRepository extends JpaRepository<Voucher, Long> {

    boolean existsByCodeIgnoreCase(String code);

    Optional<Voucher> findByCodeIgnoreCaseAndIsDeletedFalse(String code);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT v FROM Voucher v WHERE UPPER(v.code) = UPPER(:code) AND v.isDeleted = false")
    Optional<Voucher> findByCodeForUpdate(@Param("code") String code);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT v FROM Voucher v WHERE v.voucherId = :voucherId")
    Optional<Voucher> findByIdForUpdate(@Param("voucherId") Long voucherId);

    @Query("""
            SELECT v FROM Voucher v
            WHERE v.isDeleted = false
              AND v.status = com.example.hotelbooking.enums.StatusEnum.ACTIVE
              AND v.startAt <= :now
              AND v.endAt >= :now
              AND v.usedCount < v.totalQuota
              AND (
                  v.scope = com.example.hotelbooking.enums.VoucherScopeEnum.PLATFORM
                  OR (:accommodationId IS NOT NULL AND v.accommodation.accommodationId = :accommodationId)
              )
            ORDER BY v.endAt ASC
            """)
    Page<Voucher> findAvailablePublicVouchers(
            @Param("accommodationId") Long accommodationId,
            @Param("now") LocalDateTime now,
            Pageable pageable);

    Page<Voucher> findByIsDeletedFalse(Pageable pageable);

    Page<Voucher> findByIsDeleted(Boolean isDeleted, Pageable pageable);

    Page<Voucher> findByAccommodation_AccommodationIdAndIsDeletedFalse(Long accommodationId, Pageable pageable);

    Page<Voucher> findByAccommodation_AccommodationIdAndIsDeleted(Long accommodationId, Boolean isDeleted, Pageable pageable);
}
