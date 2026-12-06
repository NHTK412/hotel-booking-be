package com.example.hotelbooking.dto.voucher;

import java.math.BigDecimal;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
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
public class VoucherValidateRequestDTO {

    @NotBlank(message = "Mã voucher không được để trống")
    private String code;

    @NotNull(message = "Mã cơ sở lưu trú không được để trống")
    private Long accommodationId;

    @NotNull(message = "Giá trị đơn đặt phòng không được để trống")
    @DecimalMin(value = "0.01", message = "Giá trị đơn đặt phòng phải lớn hơn 0")
    private BigDecimal orderAmount;
}
