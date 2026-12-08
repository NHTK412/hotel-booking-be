package com.example.hotelbooking.dto.voucher;

import java.util.List;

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
public class GiftVoucherResponseDTO {

    private String voucherCode;
    private int totalTargets;
    private int giftedCount;
    private int skippedAlreadyOwned;
    private List<String> notFoundEmails;
}
