package com.example.hotelbooking.dto.auth;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class SendOtpRequestDTO {

    @NotBlank(message = "Email không được để trống")
    @Email(message = "Định dạng email không hợp lệ")
    private String email;

    @Pattern(regexp = "^(RESET_PASSWORD|REGISTER)$", message = "Mục đích OTP chỉ chấp nhận RESET_PASSWORD hoặc REGISTER")
    @Schema(description = "Mục đích gửi OTP: RESET_PASSWORD (mặc định) hoặc REGISTER", example = "REGISTER")
    private String purpose;

    public SendOtpRequestDTO(String email) {
        this.email = email;
    }
}
