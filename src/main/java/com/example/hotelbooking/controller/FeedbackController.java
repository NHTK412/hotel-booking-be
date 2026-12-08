package com.example.hotelbooking.controller;

import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.example.hotelbooking.dto.feedback.GuestFeedbackDTO;
import com.example.hotelbooking.dto.feedback.SubmitWalkInFeedbackDTO;
import com.example.hotelbooking.security.CustomUserDetails;
import com.example.hotelbooking.service.FeedbackQrService;
import com.example.hotelbooking.util.ApiResponse;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@Tag(name = "19. Phản Hồi QR Nội Bộ (Walk-in Private Feedback — Phương án A)", description = "Cấp mã QR phản hồi nội bộ sau checkout (single-use, TTL 48h, lưu trú >= 2h), khách quét gửi phản hồi không ảnh hưởng sao sàn")
@RestController
@RequiredArgsConstructor
public class FeedbackController {

    private final FeedbackQrService feedbackQrService;

    @Operation(summary = "Cấp mã QR Phản hồi nội bộ sau Checkout (Host / Manager / Lễ tân / Admin)")
    @PreAuthorize("hasAnyRole('ADMIN', 'HOST', 'MANAGER', 'RECEPTIONIST')")
    @GetMapping("/bookings/{bookingId}/feedback-qr")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getFeedbackQr(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @PathVariable Long bookingId) {
        Map<String, Object> data = feedbackQrService.generateFeedbackQrForBooking(
                userDetails.getProviderId(), bookingId);
        return ResponseEntity.ok(new ApiResponse<>(true, "Tạo mã QR phản hồi nội bộ thành công", data));
    }

    @Operation(summary = "Kiểm tra tính hợp lệ của mã QR phản hồi (Công khai)")
    @GetMapping("/feedbacks/walk-in/verify")
    public ResponseEntity<ApiResponse<Map<String, Object>>> verifyFeedbackQr(@RequestParam String token) {
        Map<String, Object> data = feedbackQrService.verifyFeedbackToken(token);
        return ResponseEntity.ok(new ApiResponse<>(true, "Mã QR phản hồi hợp lệ", data));
    }

    @Operation(summary = "Khách vãng lai quét mã QR gửi Phản hồi nội bộ (Công khai — Chặn Staff/Host tự gửi)")
    @PostMapping("/feedbacks/walk-in")
    public ResponseEntity<ApiResponse<GuestFeedbackDTO>> submitWalkInFeedback(
            @AuthenticationPrincipal CustomUserDetails authenticatedUser,
            @Valid @RequestBody SubmitWalkInFeedbackDTO req,
            HttpServletRequest httpRequest) {
        String clientIp = httpRequest != null && httpRequest.getHeader("X-Forwarded-For") != null
                ? httpRequest.getHeader("X-Forwarded-For").split(",")[0].trim()
                : (httpRequest != null ? httpRequest.getRemoteAddr() : "127.0.0.1");
        GuestFeedbackDTO saved = feedbackQrService.submitWalkInFeedback(req, authenticatedUser, clientIp);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(new ApiResponse<>(true, "Cảm ơn quý khách đã gửi phản hồi nội bộ", saved));
    }

    @Operation(summary = "Danh sách & thống kê Phản hồi nội bộ của Cơ sở (Host / Manager / Admin)")
    @PreAuthorize("hasAnyRole('ADMIN', 'HOST', 'MANAGER')")
    @GetMapping("/host/feedbacks")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getHostFeedbacks(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @RequestParam Long accommodationId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        Map<String, Object> data = feedbackQrService.listHostFeedbacks(
                userDetails.getProviderId(), accommodationId, page, size);
        return ResponseEntity.ok(new ApiResponse<>(true, "Lấy danh sách phản hồi nội bộ thành công", data));
    }

    @Operation(summary = "Danh sách Phản hồi nội bộ toàn sàn (Admin)")
    @PreAuthorize("hasRole('ADMIN')")
    @GetMapping("/admin/feedbacks")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getAdminFeedbacks(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @RequestParam(required = false) Long accommodationId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        Map<String, Object> data = feedbackQrService.listAdminFeedbacks(
                userDetails.getProviderId(), accommodationId, page, size);
        return ResponseEntity.ok(new ApiResponse<>(true, "Lấy danh sách phản hồi nội bộ toàn sàn thành công", data));
    }
}
