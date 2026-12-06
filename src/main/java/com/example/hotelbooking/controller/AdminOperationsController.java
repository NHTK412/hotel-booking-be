package com.example.hotelbooking.controller;

import java.util.Map;

import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.example.hotelbooking.enums.AccommodationStaffRoleEnum;
import com.example.hotelbooking.enums.ApprovalStatusEnum;
import com.example.hotelbooking.security.CustomUserDetails;
import com.example.hotelbooking.service.AdminOperationsService;
import com.example.hotelbooking.util.ApiResponse;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.NotNull;
import lombok.Data;
import lombok.RequiredArgsConstructor;

@Tag(name = "15. Quản Trị Hệ Thống (Admin Operations)", description = "API phê duyệt cơ sở lưu trú, gán Multi-Host, kiểm duyệt đánh giá và thống kê toàn sàn")
@RestController
@RequestMapping("/admin")
@PreAuthorize("hasRole('ADMIN')")
@RequiredArgsConstructor
public class AdminOperationsController {

    private final AdminOperationsService adminOperationsService;

    @Operation(summary = "Phê duyệt / Từ chối / Tạm khóa cơ sở lưu trú (kèm lý do & Audit Log)")
    @PatchMapping("/accommodations/{id}/approval")
    public ResponseEntity<ApiResponse<Map<String, Object>>> updateAccommodationApproval(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @PathVariable Long id,
            @RequestBody ApprovalRequest req) {
        Map<String, Object> data = adminOperationsService.updateAccommodationApproval(
                userDetails.getProviderId(), id, req.getApprovalStatus(), req.getReason());
        return ResponseEntity.ok(new ApiResponse<>(true, "Cập nhật trạng thái phê duyệt cơ sở thành công", data));
    }

    @Operation(summary = "Gán tài khoản Host hiện có vào cơ sở lưu trú (Multi-Host + Audit Log)")
    @PostMapping("/accommodations/{id}/assign-host")
    public ResponseEntity<ApiResponse<Map<String, Object>>> assignHostToAccommodation(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @PathVariable Long id,
            @RequestBody AssignHostRequest req) {
        Map<String, Object> data = adminOperationsService.assignHostToAccommodation(
                userDetails.getProviderId(), id, req.getUserId(), req.getRole());
        return ResponseEntity.ok(new ApiResponse<>(true, "Gán Host vào cơ sở lưu trú thành công", data));
    }

    @Operation(summary = "Kiểm duyệt đánh giá (Ẩn / Khôi phục đánh giá vi phạm + Audit Log)")
    @PatchMapping("/reviews/{id}/moderation")
    public ResponseEntity<ApiResponse<Map<String, Object>>> moderateReview(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @PathVariable Long id,
            @RequestBody ReviewModerationRequest req) {
        Map<String, Object> data = adminOperationsService.moderateReview(
                userDetails.getProviderId(), id, Boolean.TRUE.equals(req.getIsHidden()), req.getReason());
        return ResponseEntity.ok(new ApiResponse<>(true, "Cập nhật kiểm duyệt đánh giá thành công", data));
    }

    @Operation(summary = "Thống kê tổng quan toàn sàn (ANALYTICS.VIEW_PLATFORM)")
    @GetMapping("/analytics/platform")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getPlatformAnalytics() {
        return ResponseEntity.ok(new ApiResponse<>(true, "Lấy thống kê toàn sàn thành công",
                adminOperationsService.getPlatformAnalytics()));
    }

    @Data
    public static class ApprovalRequest {
        @NotNull
        private ApprovalStatusEnum approvalStatus;
        private String reason;
    }

    @Data
    public static class AssignHostRequest {
        @NotNull
        private Long userId;
        private AccommodationStaffRoleEnum role = AccommodationStaffRoleEnum.ROLE_MANAGER;
    }

    @Data
    public static class ReviewModerationRequest {
        @NotNull
        private Boolean isHidden;
        private String reason;
    }
}
