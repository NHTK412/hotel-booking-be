package com.example.hotelbooking.payment;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.Normalizer;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.example.hotelbooking.config.VnPayProperties;
import com.example.hotelbooking.dto.zalopay.ZaloPayResponseDTO;
import com.example.hotelbooking.enums.ProviderEnum;
import com.example.hotelbooking.util.BookingPolicyConstants;
import com.example.hotelbooking.util.crypto.HMACUtil;

/**
 * Payment Strategy cho cổng thanh toán VNPay 2.1.0 (ký và kiểm chứng HMAC-SHA512).
 */
@Component
public class VnPayGatewayAdapter implements PaymentGatewayAdapter {

    private static final Logger log = LoggerFactory.getLogger(VnPayGatewayAdapter.class);
    private static final DateTimeFormatter VNPAY_DATE_FORMATTER = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");

    private final VnPayProperties vnPayProperties;

    public VnPayGatewayAdapter(VnPayProperties vnPayProperties) {
        this.vnPayProperties = vnPayProperties;
    }

    @Override
    public ProviderEnum getProvider() {
        return ProviderEnum.VNPAY;
    }

    @Override
    public ZaloPayResponseDTO createOrder(CreateOrderCommand command) {
        ZonedDateTime now = ZonedDateTime.now(BookingPolicyConstants.SYSTEM_ZONE_ID);
        ZonedDateTime expire = now.plusMinutes(vnPayProperties.getExpireMinutes());

        String clientIp = normalizeClientIp(command.clientIp());
        String orderInfo = sanitizeOrderInfo(command.description(), command.bookingId());

        Map<String, String> vnpParams = new TreeMap<>();
        vnpParams.put("vnp_Version", vnPayProperties.getVersion());
        vnpParams.put("vnp_Command", vnPayProperties.getCommand());
        vnpParams.put("vnp_TmnCode", vnPayProperties.getTmnCode());
        vnpParams.put("vnp_Amount", String.valueOf(command.amountVnd() * 100L));
        vnpParams.put("vnp_CurrCode", "VND");
        vnpParams.put("vnp_TxnRef", command.appTransId());
        vnpParams.put("vnp_OrderInfo", orderInfo);
        vnpParams.put("vnp_OrderType", vnPayProperties.getOrderType());
        vnpParams.put("vnp_Locale", vnPayProperties.getLocale());
        vnpParams.put("vnp_ReturnUrl", vnPayProperties.getReturnUrl());
        vnpParams.put("vnp_IpAddr", clientIp);
        vnpParams.put("vnp_CreateDate", now.format(VNPAY_DATE_FORMATTER));
        vnpParams.put("vnp_ExpireDate", expire.format(VNPAY_DATE_FORMATTER));

        String hashData = buildHashData(vnpParams);
        String queryString = buildQueryString(vnpParams);
        String secureHash = sign(hashData);
        String paymentUrl = vnPayProperties.getPayUrl() + "?" + queryString + "&vnp_SecureHash=" + secureHash;

        return ZaloPayResponseDTO.builder()
                .returnCode(1)
                .returnMessage("Tạo URL thanh toán VNPay thành công")
                .orderUrl(paymentUrl)
                .paymentUrl(paymentUrl)
                .orderToken(command.appTransId())
                .provider(ProviderEnum.VNPAY.name())
                .build();
    }

    @Override
    public boolean verifyCallbackMac(String dataStr, String reqMac) {
        if (dataStr == null || reqMac == null || reqMac.isBlank()) {
            return false;
        }
        try {
            String expected = sign(dataStr);
            return constantTimeEquals(expected, reqMac);
        } catch (Exception ex) {
            log.error("Lỗi xác thực chữ ký HMAC-SHA512 VNPay: {}", ex.getMessage());
            return false;
        }
    }

    /**
     * Xác thực chữ ký HMAC-SHA512 cho bộ tham số VNPay IPN hoặc Return URL.
     */
    public boolean verifySignature(Map<String, String> params) {
        if (params == null || params.isEmpty()) {
            return false;
        }
        String receivedHash = params.get("vnp_SecureHash");
        if (receivedHash == null || receivedHash.isBlank()) {
            return false;
        }

        Map<String, String> filtered = new TreeMap<>();
        for (Map.Entry<String, String> entry : params.entrySet()) {
            String key = entry.getKey();
            String value = entry.getValue();
            if (key == null || value == null || value.isBlank()) {
                continue;
            }
            if ("vnp_SecureHash".equalsIgnoreCase(key) || "vnp_SecureHashType".equalsIgnoreCase(key)) {
                continue;
            }
            filtered.put(key, value);
        }

        String hashData = buildHashData(filtered);
        return verifyCallbackMac(hashData, receivedHash);
    }

    public String signParams(Map<String, String> params) {
        Map<String, String> sorted = new TreeMap<>();
        for (Map.Entry<String, String> entry : params.entrySet()) {
            String key = entry.getKey();
            String value = entry.getValue();
            if (key == null || value == null || value.isBlank()) {
                continue;
            }
            if ("vnp_SecureHash".equalsIgnoreCase(key) || "vnp_SecureHashType".equalsIgnoreCase(key)) {
                continue;
            }
            sorted.put(key, value);
        }
        return sign(buildHashData(sorted));
    }

    private String sign(String data) {
        String hash = HMACUtil.HMacHexStringEncode(HMACUtil.HMACSHA512, vnPayProperties.getHashSecret(), data);
        if (hash == null) {
            throw new IllegalStateException("Không thể tạo chữ ký HMAC-SHA512 cho VNPay.");
        }
        return hash;
    }

    private String buildHashData(Map<String, String> sortedParams) {
        StringBuilder sb = new StringBuilder();
        boolean first = true;
        for (Map.Entry<String, String> entry : sortedParams.entrySet()) {
            if (entry.getValue() == null || entry.getValue().isBlank()) {
                continue;
            }
            if (!first) {
                sb.append('&');
            }
            first = false;
            sb.append(entry.getKey())
                    .append('=')
                    .append(URLEncoder.encode(entry.getValue(), StandardCharsets.US_ASCII));
        }
        return sb.toString();
    }

    private String buildQueryString(Map<String, String> sortedParams) {
        StringBuilder sb = new StringBuilder();
        boolean first = true;
        for (Map.Entry<String, String> entry : sortedParams.entrySet()) {
            if (entry.getValue() == null || entry.getValue().isBlank()) {
                continue;
            }
            if (!first) {
                sb.append('&');
            }
            first = false;
            sb.append(URLEncoder.encode(entry.getKey(), StandardCharsets.US_ASCII))
                    .append('=')
                    .append(URLEncoder.encode(entry.getValue(), StandardCharsets.US_ASCII));
        }
        return sb.toString();
    }

    private String normalizeClientIp(String clientIp) {
        if (clientIp == null || clientIp.isBlank() || "0:0:0:0:0:0:0:1".equals(clientIp) || "::1".equals(clientIp)) {
            return "127.0.0.1";
        }
        String trimmed = clientIp.trim();
        int commaIdx = trimmed.indexOf(',');
        return commaIdx > 0 ? trimmed.substring(0, commaIdx).trim() : trimmed;
    }

    private String sanitizeOrderInfo(String description, Long bookingId) {
        String base = (description == null || description.isBlank())
                ? "Thanh toan dat phong #" + bookingId
                : description;
        String normalized = Normalizer.normalize(base, Normalizer.Form.NFD)
                .replaceAll("\\p{InCombiningDiacriticalMarks}+", "")
                .replace('đ', 'd')
                .replace('Đ', 'D')
                .replaceAll("[^a-zA-Z0-9 #._-]", " ")
                .replaceAll("\\s+", " ")
                .trim();
        if (normalized.isEmpty()) {
            return "Thanh toan dat phong " + bookingId;
        }
        return normalized.length() > 250 ? normalized.substring(0, 250) : normalized;
    }

    private boolean constantTimeEquals(String expected, String actual) {
        if (expected == null || actual == null) {
            return false;
        }
        byte[] a = expected.toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8);
        byte[] b = actual.toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8);
        return MessageDigest.isEqual(a, b);
    }
}
