package com.example.hotelbooking.dto.wallet;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * DTO phản hồi sau khi gửi mã OTP xác nhận rút tiền qua email.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SendWithdrawalOtpResponseDTO {

    /** Địa chỉ email đã che một phần để hiển thị cho người dùng. */
    private String maskedEmail;

    /** Thời gian hiệu lực của mã OTP (giây). */
    private long ttlSeconds;

    /** Thời gian chờ trước khi được phép gửi lại mã OTP (giây). */
    private long cooldownSeconds;
}
