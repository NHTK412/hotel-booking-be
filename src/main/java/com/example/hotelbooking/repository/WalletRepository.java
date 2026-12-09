package com.example.hotelbooking.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.example.hotelbooking.enums.WalletOwnerTypeEnum;
import com.example.hotelbooking.model.Wallet;

import jakarta.persistence.LockModeType;

@Repository
public interface WalletRepository extends JpaRepository<Wallet, Long> {

    Optional<Wallet> findByOwnerTypeAndOwnerId(WalletOwnerTypeEnum ownerType, Long ownerId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT w FROM Wallet w WHERE w.ownerType = :ownerType AND w.ownerId = :ownerId")
    Optional<Wallet> findByOwnerTypeAndOwnerIdForUpdate(
            @Param("ownerType") WalletOwnerTypeEnum ownerType,
            @Param("ownerId") Long ownerId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT w FROM Wallet w WHERE w.walletId = :walletId")
    Optional<Wallet> findByIdForUpdate(@Param("walletId") Long walletId);
}
