package com.example.hotelbooking.dto.wallet;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CommissionSettingDTO {

    @NotNull(message = "Tỷ lệ hoa hồng không được để trống")
    @DecimalMin(value = "0.00", message = "Tỷ lệ hoa hồng không được nhỏ hơn 0%")
    @DecimalMax(value = "50.00", message = "Tỷ lệ hoa hồng tối đa là 50%")
    private BigDecimal commissionPercent;

    private String description;
    private Long updatedBy;
    private LocalDateTime updatedAt;
}
