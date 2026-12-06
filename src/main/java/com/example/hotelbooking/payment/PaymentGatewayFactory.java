package com.example.hotelbooking.payment;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Component;

import com.example.hotelbooking.enums.ProviderEnum;
import com.example.hotelbooking.exception.BadRequestException;

@Component
public class PaymentGatewayFactory {

    private final Map<ProviderEnum, PaymentGatewayAdapter> adapters = new EnumMap<>(ProviderEnum.class);

    public PaymentGatewayFactory(List<PaymentGatewayAdapter> adapterList) {
        if (adapterList != null) {
            for (PaymentGatewayAdapter adapter : adapterList) {
                adapters.put(adapter.getProvider(), adapter);
            }
        }
    }

    public PaymentGatewayAdapter getAdapter(ProviderEnum provider) {
        ProviderEnum resolved = provider != null ? provider : ProviderEnum.ZALOPAY;
        PaymentGatewayAdapter adapter = adapters.get(resolved);
        if (adapter == null) {
            throw new BadRequestException("UNSUPPORTED_PAYMENT_PROVIDER",
                    "Cổng thanh toán '" + resolved + "' chưa được hỗ trợ.");
        }
        return adapter;
    }
}
