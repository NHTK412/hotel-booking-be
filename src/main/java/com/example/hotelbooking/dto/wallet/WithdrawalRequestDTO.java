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
public class WithdrawalRequestDTO {
    private Long withdrawalId;
    private Long walletId;
    private String ownerType;
    private Long ownerId;
    private String ownerName;
    private Long requestedByUserId;
    private BigDecimal amount;
    private String bankName;
    private String bankAccountNumber;
    private String bankAccountName;
    private String status;
    private String adminNote;
    private String proofImageUrl;
    private Long processedBy;
    private LocalDateTime processedAt;
    private LocalDateTime createdAt;
}
