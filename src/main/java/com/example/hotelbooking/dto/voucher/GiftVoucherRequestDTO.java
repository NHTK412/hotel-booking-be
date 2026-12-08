package com.example.hotelbooking.dto.voucher;

import java.util.List;

import com.example.hotelbooking.enums.VoucherGiftTargetEnum;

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
public class GiftVoucherRequestDTO {

    @NotNull(message = "Vui lòng chọn đối tượng nhận voucher")
    private VoucherGiftTargetEnum targetType;

    private List<String> emails;
}
