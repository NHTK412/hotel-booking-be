package com.example.hotelbooking.dto.voucher;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import com.example.hotelbooking.enums.StatusEnum;
import com.example.hotelbooking.enums.VoucherDiscountTypeEnum;
import com.example.hotelbooking.enums.VoucherScopeEnum;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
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
public class VoucherRequestDTO {

    @NotBlank(message = "Mã voucher không được để trống")
    @Size(min = 3, max = 50, message = "Mã voucher phải từ 3 đến 50 ký tự")
    private String code;

    @NotNull(message = "Phạm vi áp dụng (PLATFORM/ACCOMMODATION) là bắt buộc")
    private VoucherScopeEnum scope;

    private Long accommodationId;

    @NotNull(message = "Loại giảm giá (PERCENTAGE/FIXED_AMOUNT) là bắt buộc")
    private VoucherDiscountTypeEnum discountType;

    @NotNull(message = "Giá trị giảm không được để trống")
    @DecimalMin(value = "0.01", message = "Giá trị giảm phải lớn hơn 0")
    private BigDecimal discountValue;

    @DecimalMin(value = "0.01", message = "Giảm tối đa phải lớn hơn 0")
    private BigDecimal maxDiscountAmount;

    @DecimalMin(value = "0.00", message = "Giá trị đơn tối thiểu không được âm")
    private BigDecimal minOrderValue;

    @NotNull(message = "Tổng số lượt sử dụng là bắt buộc")
    @Min(value = 1, message = "Tổng số lượt sử dụng phải lớn hơn hoặc bằng 1")
    private Integer totalQuota;

    @Min(value = 1, message = "Số lượt tối đa mỗi người dùng phải >= 1")
    private Integer maxUsagePerUser;

    @NotNull(message = "Thời gian bắt đầu không được để trống")
    private LocalDateTime startAt;

    @NotNull(message = "Thời gian kết thúc không được để trống")
    private LocalDateTime endAt;

    private StatusEnum status;
}
