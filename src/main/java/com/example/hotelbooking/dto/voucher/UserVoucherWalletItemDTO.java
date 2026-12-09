package com.example.hotelbooking.dto.voucher;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import com.example.hotelbooking.enums.StatusEnum;
import com.example.hotelbooking.enums.UserVoucherSourceEnum;
import com.example.hotelbooking.enums.VoucherDiscountTypeEnum;
import com.example.hotelbooking.enums.VoucherScopeEnum;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UserVoucherWalletItemDTO {

    private Long userVoucherId;
    private Long voucherId;
    private String code;
    private VoucherScopeEnum scope;
    private Long accommodationId;
    private String accommodationName;
    private VoucherDiscountTypeEnum discountType;
    private BigDecimal discountValue;
    private BigDecimal maxDiscountAmount;
    private BigDecimal minOrderValue;
    private Integer totalQuota;
    private Integer usedCount;
    private Integer remainingQuota;
    private Integer maxUsagePerUser;
    private Long userUsedCount;
    private LocalDateTime startAt;
    private LocalDateTime endAt;
    private StatusEnum status;
    private UserVoucherSourceEnum source;
    private LocalDateTime savedAt;
    /** AVAILABLE, USED, EXPIRED, INACTIVE */
    private String walletStatus;
    private boolean eligibleForOrder;
    private String ineligibleReason;
    private BigDecimal estimatedDiscount;
}
