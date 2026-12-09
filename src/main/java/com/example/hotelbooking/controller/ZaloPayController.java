package com.example.hotelbooking.controller;

import java.util.Map;

import org.json.JSONObject;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import com.example.hotelbooking.dto.zalopay.CreateOrderRequest;
import com.example.hotelbooking.dto.zalopay.ZaloPayResponseDTO;
import com.example.hotelbooking.exception.AccessDeniedException;
import com.example.hotelbooking.security.CustomUserDetails;
import com.example.hotelbooking.service.ZaloPayService;
import com.example.hotelbooking.util.ApiResponse;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;

@Tag(name = "10. Cổng Thanh Toán (Payments & VNPay)", description = "Các API tạo đơn hàng thanh toán theo Payment Strategy Pattern (mặc định VNPay) và tiếp nhận Webhook Callback")
@RestController
public class ZaloPayController {

    private final ZaloPayService zaloPayService;

    public ZaloPayController(ZaloPayService zaloPayService) {
        this.zaloPayService = zaloPayService;
    }

    @Operation(summary = "Tạo đơn hàng thanh toán (Khách hàng)", description = "Khởi tạo giao dịch thanh toán (mặc định VNPay), hỗ trợ Idempotency Key và trả về đường link mở cổng thanh toán")
    @PreAuthorize("hasRole('CUSTOMER')")
    @PostMapping({"/zalopay/create-order", "/payments/create-order"})
    public ResponseEntity<ApiResponse<ZaloPayResponseDTO>> createOrder(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @Valid @RequestBody CreateOrderRequest req,
            HttpServletRequest httpRequest) throws Exception {

        if (userDetails == null) {
            throw new AccessDeniedException("Yêu cầu đăng nhập hợp lệ.");
        }
        String clientIp = resolveClientIp(httpRequest);
        ZaloPayResponseDTO res = zaloPayService.createOrder(
                userDetails.getUserId(), userDetails.getUsername(), req, clientIp);
        return ResponseEntity.ok(new ApiResponse<>(true, "Tạo đơn hàng thanh toán thành công", res));
    }

    /**
     * @deprecated ZaloPay Sandbox đã hết hạn; sử dụng {@code GET /payments/vnpay/ipn} cho VNPay.
     */
    @Deprecated
    @Operation(summary = "[Deprecated] Tiếp nhận Webhook Callback từ ZaloPay (Công khai / Server-to-Server)", description = "Giữ lại cho dữ liệu lịch sử; luồng mới sử dụng GET /payments/vnpay/ipn")
    @PostMapping({"/zalopay/callback", "/payments/zalopay/callback"})
    public String callback(@RequestBody Map<String, Object> cbdata) throws Exception {
        String dataStr = (String) cbdata.get("data");
        String reqMac = (String) cbdata.get("mac");

        JSONObject result = zaloPayService.handleCallback(dataStr, reqMac);
        return result.toString();
    }

    private String resolveClientIp(HttpServletRequest request) {
        if (request == null) {
            return "127.0.0.1";
        }
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return forwarded.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }
}
