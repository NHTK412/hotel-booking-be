package com.example.hotelbooking.dto.voucher;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import com.example.hotelbooking.enums.StatusEnum;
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
public class VoucherResponseDTO {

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
    private LocalDateTime startAt;
    private LocalDateTime endAt;
    private StatusEnum status;
    private LocalDateTime createdAt;
}
