package com.example.hotelbooking.controller;

import java.util.Map;

import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.example.hotelbooking.dto.booking.BookingDetailDTO;
import com.example.hotelbooking.security.CustomUserDetails;
import com.example.hotelbooking.service.CheckInQrService;
import com.example.hotelbooking.util.ApiResponse;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;
import lombok.RequiredArgsConstructor;

@Tag(name = "17. Mã QR Check-in Ký Số (Signed Check-in QR)", description = "Cấp phát và xác thực mã QR Check-in ký HMAC-SHA256 (TTL 24 giờ)")
@RestController
@RequestMapping("/bookings")
@RequiredArgsConstructor
public class CheckInQrController {

    private final CheckInQrService checkInQrService;

    @Operation(summary = "Lấy mã QR Check-in ký HMAC-SHA256 cho đơn CONFIRMED (TTL 24h)")
    @GetMapping("/{bookingId}/qr-token")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getQrToken(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @PathVariable Long bookingId) {
        String token = checkInQrService.getQrTokenForUser(userDetails.getProviderId(), bookingId);
        return ResponseEntity.ok(new ApiResponse<>(true, "Tạo mã QR Check-in thành công",
                Map.of(
                        "bookingId", bookingId,
                        "checkInQrToken", token,
                        "ttlHours", CheckInQrService.CHECKIN_QR_HMAC_TTL_HOURS)));
    }

    @Operation(summary = "Quét mã QR Check-in cho Lễ tân / Quản lý / Admin")
    @PreAuthorize("hasAnyRole('ADMIN', 'HOST')")
    @PostMapping("/check-in-by-qr")
    public ResponseEntity<ApiResponse<BookingDetailDTO>> checkInByQr(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @RequestBody CheckInQrRequest request) {
        BookingDetailDTO checkedIn = checkInQrService.checkInByQr(
                userDetails.getProviderId(), request.getToken());
        return ResponseEntity.ok(new ApiResponse<>(true, "Check-in bằng mã QR thành công", checkedIn));
    }

    @Data
    public static class CheckInQrRequest {
        @NotBlank(message = "Mã QR không được để trống")
        private String token;
    }
}
