package com.example.hotelbooking.dto.wallet;

import java.math.BigDecimal;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class CreateWithdrawalRequestDTO {

    @NotNull(message = "Số tiền rút không được để trống")
    @DecimalMin(value = "50000", message = "Số tiền rút tối thiểu là 50.000 VNĐ")
    private BigDecimal amount;

    @NotBlank(message = "Tên ngân hàng không được để trống")
    @Size(max = 100, message = "Tên ngân hàng tối đa 100 ký tự")
    private String bankName;

    @NotBlank(message = "Số tài khoản ngân hàng không được để trống")
    @Size(max = 50, message = "Số tài khoản tối đa 50 ký tự")
    private String bankAccountNumber;

    @NotBlank(message = "Tên chủ tài khoản không được để trống")
    @Size(max = 150, message = "Tên chủ tài khoản tối đa 150 ký tự")
    private String bankAccountName;

    /** Mã OTP 6 chữ số xác thực rút tiền qua email (bắt buộc cho yêu cầu rút tiền ví cơ sở). */
    @Size(max = 10, message = "Mã OTP không hợp lệ")
    private String otp;
}
