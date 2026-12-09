package com.example.hotelbooking.payment;

import java.util.HashMap;
import java.util.Map;

import org.json.JSONObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

import com.example.hotelbooking.config.ZaloPayProperties;
import com.example.hotelbooking.dto.zalopay.ZaloPayResponseDTO;
import com.example.hotelbooking.enums.ProviderEnum;
import com.example.hotelbooking.event.PaymentGatewayUnavailableEvent;
import com.example.hotelbooking.exception.ServiceUnavailableException;
import com.example.hotelbooking.util.crypto.HMACUtil;

/**
 * @deprecated ZaloPay Sandbox đã hết hạn; hệ thống chuyển sang {@link VnPayGatewayAdapter} từ Sprint 6 (HBV2-39).
 */
@Deprecated
@Component
public class ZaloPayGatewayAdapter implements PaymentGatewayAdapter {

    private static final Logger log = LoggerFactory.getLogger(ZaloPayGatewayAdapter.class);
    public static final int PAYMENT_GATEWAY_TIMEOUT_MS = 5000;
    public static final int PAYMENT_RETRY_LIMIT = 3;

    private final ZaloPayProperties zaloPayProperties;
    private final ApplicationEventPublisher eventPublisher;
    private final RestClient restClient;

    public ZaloPayGatewayAdapter(ZaloPayProperties zaloPayProperties, ApplicationEventPublisher eventPublisher) {
        this.zaloPayProperties = zaloPayProperties;
        this.eventPublisher = eventPublisher;

        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(PAYMENT_GATEWAY_TIMEOUT_MS);
        requestFactory.setReadTimeout(PAYMENT_GATEWAY_TIMEOUT_MS);
        this.restClient = RestClient.builder()
                .requestFactory(requestFactory)
                .build();
    }

    @Override
    public ProviderEnum getProvider() {
        return ProviderEnum.ZALOPAY;
    }

    @Override
    public ZaloPayResponseDTO createOrder(CreateOrderCommand command) {
        Map<String, Object> order = new HashMap<>();
        order.put("app_id", zaloPayProperties.getAppId());
        order.put("app_trans_id", command.appTransId());
        order.put("app_user", command.appUser());
        order.put("amount", command.amountVnd());
        order.put("app_time", System.currentTimeMillis());
        order.put("bank_code", "zalopayapp");
        order.put("description", command.description() != null ? command.description() : "Thanh toán đặt phòng");
        order.put("item", "[]");

        JSONObject embedData = new JSONObject();
        embedData.put("redirecturl", zaloPayProperties.getRedirectUrl());
        order.put("embed_data", embedData.toString());
        order.put("callback_url", zaloPayProperties.getCallbackUrl());

        String data = order.get("app_id") + "|"
                + order.get("app_trans_id") + "|"
                + order.get("app_user") + "|"
                + order.get("amount") + "|"
                + order.get("app_time") + "|"
                + order.get("embed_data") + "|"
                + order.get("item");

        String mac = HMACUtil.HMacHexStringEncode(HMACUtil.HMACSHA256, zaloPayProperties.getKey1(), data);
        order.put("mac", mac);

        MultiValueMap<String, String> formData = new LinkedMultiValueMap<>();
        for (Map.Entry<String, Object> entry : order.entrySet()) {
            formData.add(entry.getKey(), String.valueOf(entry.getValue()));
        }

        Exception lastException = null;
        for (int attempt = 1; attempt <= PAYMENT_RETRY_LIMIT; attempt++) {
            try {
                ZaloPayResponseDTO response = restClient.post()
                        .uri(zaloPayProperties.getEndpoint())
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .body(formData)
                        .retrieve()
                        .body(ZaloPayResponseDTO.class);
                if (response == null) {
                    throw new IllegalStateException("ZaloPay trả về phản hồi rỗng.");
                }
                return response;
            } catch (Exception ex) {
                lastException = ex;
                log.warn("ZaloPay createOrder thất bại lần {}/{} cho booking {}: {}",
                        attempt, PAYMENT_RETRY_LIMIT, command.bookingId(), ex.getMessage());
            }
        }

        String reason = lastException != null ? lastException.getMessage() : "Gateway timeout";
        eventPublisher.publishEvent(new PaymentGatewayUnavailableEvent(
                command.bookingId(), ProviderEnum.ZALOPAY, reason));
        throw new ServiceUnavailableException("PAYMENT_GATEWAY_UNAVAILABLE",
                "Cổng thanh toán ZaloPay hiện không phản hồi sau " + PAYMENT_RETRY_LIMIT + " lần thử.");
    }

    @Override
    public boolean verifyCallbackMac(String dataStr, String reqMac) {
        if (dataStr == null || reqMac == null || reqMac.isBlank()) {
            return false;
        }
        try {
            String expectedMac = HMACUtil.HMacHexStringEncode(
                    HMACUtil.HMACSHA256, zaloPayProperties.getKey2(), dataStr);
            return expectedMac != null && expectedMac.equalsIgnoreCase(reqMac);
        } catch (Exception ex) {
            log.error("Lỗi xác thực chữ ký MAC ZaloPay: {}", ex.getMessage());
            return false;
        }
    }
}
