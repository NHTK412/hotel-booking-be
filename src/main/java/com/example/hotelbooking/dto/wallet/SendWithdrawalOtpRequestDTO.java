package com.example.hotelbooking.dto.wallet;

import java.math.BigDecimal;

import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * DTO chứa ngữ cảnh giao dịch rút tiền để nhúng vào email gửi mã OTP xác nhận.
 */
@Data
public class SendWithdrawalOtpRequestDTO {

    /** Số tiền dự kiến rút (VNĐ). */
    private BigDecimal amount;

    /** Tên ngân hàng thụ hưởng. */
    @Size(max = 100, message = "Tên ngân hàng tối đa 100 ký tự")
    private String bankName;

    /** Số tài khoản ngân hàng thụ hưởng. */
    @Size(max = 50, message = "Số tài khoản tối đa 50 ký tự")
    private String bankAccountNumber;

    /** Tên chủ tài khoản thụ hưởng. */
    @Size(max = 150, message = "Tên chủ tài khoản tối đa 150 ký tự")
    private String bankAccountName;
}
