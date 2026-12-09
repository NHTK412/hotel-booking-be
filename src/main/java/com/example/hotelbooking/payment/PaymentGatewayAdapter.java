package com.example.hotelbooking.payment;

import com.example.hotelbooking.dto.zalopay.ZaloPayResponseDTO;
import com.example.hotelbooking.enums.ProviderEnum;

public interface PaymentGatewayAdapter {

    record CreateOrderCommand(
            Long bookingId,
            String appTransId,
            String appUser,
            long amountVnd,
            String description,
            String clientIp) {

        public CreateOrderCommand(
                Long bookingId,
                String appTransId,
                String appUser,
                long amountVnd,
                String description) {
            this(bookingId, appTransId, appUser, amountVnd, description, "127.0.0.1");
        }
    }

    ProviderEnum getProvider();

    ZaloPayResponseDTO createOrder(CreateOrderCommand command);

    boolean verifyCallbackMac(String dataStr, String reqMac);
}
