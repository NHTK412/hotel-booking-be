package com.example.hotelbooking.controller;

import java.util.Map;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.example.hotelbooking.dto.common.PagedResponse;
import com.example.hotelbooking.dto.notification.NotificationResponseDTO;
import com.example.hotelbooking.security.CustomUserDetails;
import com.example.hotelbooking.service.NotificationService;
import com.example.hotelbooking.util.ApiResponse;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;

@Tag(name = "13. Lịch Sử Thông Báo (Notifications)", description = "API xem lịch sử thông báo, đếm chưa đọc và đánh dấu đã đọc (chống IDOR)")
@RestController
@RequestMapping("/notifications")
@RequiredArgsConstructor
public class NotificationController {

    private final NotificationService notificationService;

    @Operation(summary = "Lấy danh sách thông báo của người dùng hiện tại", description = "Hỗ trợ phân trang 0-based và lọc theo trạng thái đã đọc (isRead)")
    @GetMapping
    public ResponseEntity<ApiResponse<PagedResponse<NotificationResponseDTO>>> listNotifications(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @RequestParam(required = false) Boolean isRead,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        PagedResponse<NotificationResponseDTO> data = notificationService.listNotifications(
                userDetails.getProviderId(), isRead, page, size);
        return ResponseEntity.ok(new ApiResponse<>(true, "Lấy danh sách thông báo thành công", data));
    }

    @Operation(summary = "Đếm số lượng thông báo chưa đọc")
    @GetMapping("/unread-count")
    public ResponseEntity<ApiResponse<Map<String, Long>>> getUnreadCount(
            @AuthenticationPrincipal CustomUserDetails userDetails) {
        long unreadCount = notificationService.getUnreadCount(userDetails.getProviderId());
        return ResponseEntity.ok(new ApiResponse<>(true, "Lấy số lượng thông báo chưa đọc thành công",
                Map.of("unreadCount", unreadCount)));
    }

    @Operation(summary = "Đánh dấu 1 thông báo là đã đọc (Chống IDOR)")
    @PatchMapping("/{id}/read")
    public ResponseEntity<ApiResponse<NotificationResponseDTO>> markAsRead(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @PathVariable Long id) {
        NotificationResponseDTO updated = notificationService.markAsRead(userDetails.getProviderId(), id);
        return ResponseEntity.ok(new ApiResponse<>(true, "Đánh dấu đã đọc thành công", updated));
    }

    @Operation(summary = "Đánh dấu toàn bộ thông báo của tôi là đã đọc")
    @PatchMapping("/read-all")
    public ResponseEntity<ApiResponse<Map<String, Integer>>> markAllAsRead(
            @AuthenticationPrincipal CustomUserDetails userDetails) {
        int updatedCount = notificationService.markAllAsRead(userDetails.getProviderId());
        return ResponseEntity.ok(new ApiResponse<>(true, "Đã đánh dấu tất cả thông báo là đã đọc",
                Map.of("updatedCount", updatedCount)));
    }
}
