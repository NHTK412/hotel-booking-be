package com.example.hotelbooking.controller;

import java.util.Map;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.example.hotelbooking.service.ZaloPayService;
import com.example.hotelbooking.util.ApiResponse;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;

@Tag(name = "10. Cổng Thanh Toán (Payments & VNPay)", description = "Các API tiếp nhận IPN Idempotent và Return URL từ cổng thanh toán VNPay 2.1.0")
@RestController
@RequestMapping("/payments/vnpay")
@RequiredArgsConstructor
public class VnPayController {

    private final ZaloPayService paymentService;

    @Operation(summary = "Tiếp nhận Webhook IPN từ VNPay (Công khai / Server-to-Server)",
            description = "Xác thực chữ ký HMAC-SHA512, khóa bi quan chống IPN trùng lặp, đối chiếu số tiền và bảo vệ Late Webhook")
    @GetMapping("/ipn")
    public ResponseEntity<Map<String, String>> handleIpn(@RequestParam Map<String, String> params) {
        return ResponseEntity.ok(paymentService.handleVnPayIpn(params));
    }

    @Operation(summary = "Return URL sau khi khách hoàn tất trên cổng VNPay (Công khai)",
            description = "Kiểm chứng chữ ký HMAC-SHA512 để hiển thị kết quả tạm thời cho WebView/Trình duyệt; trạng thái chính thức được xác nhận qua IPN và Polling")
    @GetMapping("/return")
    public ResponseEntity<ApiResponse<Map<String, Object>>> handleReturn(@RequestParam Map<String, String> params) {
        Map<String, Object> result = paymentService.verifyVnPayReturn(params);
        boolean success = Boolean.TRUE.equals(result.get("success"));
        String message = success
                ? "Thanh toán VNPay thành công, đang xác nhận đơn đặt phòng"
                : "Giao dịch VNPay chưa hoàn tất hoặc chữ ký không hợp lệ";
        return ResponseEntity.ok(new ApiResponse<>(success, message, result));
    }
}
