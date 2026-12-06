package com.example.hotelbooking.dto.refund;

import java.math.BigDecimal;

import com.example.hotelbooking.enums.BookingStatusEnum;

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
public class CancelPreviewResponseDTO {
    private Long bookingId;
    private BookingStatusEnum currentStatus;
    private Integer refundPercent;
    private BigDecimal refundAmount;
    private boolean requiresZeroRefundConfirmation;
    private String policyDescription;
}
