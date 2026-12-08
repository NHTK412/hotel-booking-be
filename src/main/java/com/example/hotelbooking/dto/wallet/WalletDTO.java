package com.example.hotelbooking.dto.wallet;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class WalletDTO {
    private Long walletId;
    private String ownerType;
    private Long ownerId;
    private BigDecimal availableBalance;
    private BigDecimal pendingBalance;
    private BigDecimal lockedBalance;
    private String currency;
    private String status;
    private BigDecimal platformCommissionPercent;
    private LocalDateTime updatedAt;
}
