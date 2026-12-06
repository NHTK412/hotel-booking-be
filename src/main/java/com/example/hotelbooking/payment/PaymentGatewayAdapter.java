package com.example.hotelbooking.payment;

import com.example.hotelbooking.dto.zalopay.ZaloPayResponseDTO;
import com.example.hotelbooking.enums.ProviderEnum;

public interface PaymentGatewayAdapter {

    record CreateOrderCommand(
            Long bookingId,
            String appTransId,
            String appUser,
            long amountVnd,
            String description) {
    }

    ProviderEnum getProvider();

    ZaloPayResponseDTO createOrder(CreateOrderCommand command);

    boolean verifyCallbackMac(String dataStr, String reqMac);
}
