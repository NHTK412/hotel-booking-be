package com.example.hotelbooking.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

import lombok.Getter;
import lombok.Setter;

/**
 * Cấu hình cổng thanh toán VNPay 2.1.0 (Zero-Secret: giá trị thật nạp từ biến môi trường).
 */
@Configuration
@ConfigurationProperties(prefix = "vnpay")
@Getter
@Setter
public class VnPayProperties {

    private String tmnCode = "DEMO";
    private String hashSecret = "test";
    private String payUrl = "https://sandbox.vnpayment.vn/paymentv2/vpcpay.html";
    private String returnUrl = "http://localhost:8080/api/payments/vnpay/return";
    private String version = "2.1.0";
    private String command = "pay";
    private String orderType = "other";
    private String locale = "vn";
    private int expireMinutes = 15;
}
