package com.example.hotelbooking.repository;

import java.util.Optional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.example.hotelbooking.enums.WithdrawalStatusEnum;
import com.example.hotelbooking.model.WithdrawalRequest;

import jakarta.persistence.LockModeType;

@Repository
public interface WithdrawalRequestRepository extends JpaRepository<WithdrawalRequest, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM WithdrawalRequest r WHERE r.withdrawalId = :withdrawalId")
    Optional<WithdrawalRequest> findByIdForUpdate(@Param("withdrawalId") Long withdrawalId);

    Page<WithdrawalRequest> findByWallet_WalletIdOrderByCreatedAtDesc(Long walletId, Pageable pageable);

    Page<WithdrawalRequest> findByStatusOrderByCreatedAtDesc(WithdrawalStatusEnum status, Pageable pageable);

    Page<WithdrawalRequest> findAllByOrderByCreatedAtDesc(Pageable pageable);
}
