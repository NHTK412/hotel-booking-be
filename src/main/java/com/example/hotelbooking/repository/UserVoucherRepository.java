package com.example.hotelbooking.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.example.hotelbooking.model.UserVoucher;

@Repository
public interface UserVoucherRepository extends JpaRepository<UserVoucher, Long> {

    @Query("""
            SELECT uv FROM UserVoucher uv
            JOIN FETCH uv.voucher v
            LEFT JOIN FETCH v.accommodation
            WHERE uv.user.id = :userId
              AND v.isDeleted = false
            ORDER BY uv.savedAt DESC
            """)
    List<UserVoucher> findWalletByUserId(@Param("userId") Long userId);

    boolean existsByUser_IdAndVoucher_VoucherId(Long userId, Long voucherId);

    Optional<UserVoucher> findByUser_IdAndVoucher_VoucherId(Long userId, Long voucherId);
}
