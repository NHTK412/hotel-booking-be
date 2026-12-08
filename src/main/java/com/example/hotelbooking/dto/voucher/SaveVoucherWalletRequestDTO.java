package com.example.hotelbooking.dto.voucher;

import jakarta.validation.constraints.NotBlank;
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
public class SaveVoucherWalletRequestDTO {

    @NotBlank(message = "Mã voucher không được để trống")
    private String code;
}
