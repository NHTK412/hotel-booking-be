package com.example.hotelbooking.dto.refund;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import com.example.hotelbooking.enums.RefundStatusEnum;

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
public class RefundResponseDTO {
    private Long refundId;
    private Long bookingId;
    private Long paymentId;
    private BigDecimal amount;
    private Integer refundPercent;
    private String reason;
    private RefundStatusEnum status;
    private Long processedBy;
    private LocalDateTime processedAt;
    private LocalDateTime createdAt;
}
