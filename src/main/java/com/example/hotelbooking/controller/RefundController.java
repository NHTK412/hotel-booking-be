package com.example.hotelbooking.controller;

import java.util.List;

import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.example.hotelbooking.dto.refund.RefundResponseDTO;
import com.example.hotelbooking.enums.RefundStatusEnum;
import com.example.hotelbooking.security.CustomUserDetails;
import com.example.hotelbooking.service.RefundService;
import com.example.hotelbooking.util.ApiResponse;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;

@Tag(name = "11. Hoàn Tiền & Đối Soát (Refunds)", description = "Các API tra cứu và phê duyệt yêu cầu hoàn tiền cho đơn hủy hoặc thanh toán trễ")
@RestController
@RequestMapping("/refunds")
@RequiredArgsConstructor
public class RefundController {

    private final RefundService refundService;

    @Operation(summary = "Xem danh sách yêu cầu hoàn tiền (Admin & Manager)", description = "Admin xem toàn bộ hoặc lọc theo trạng thái; Manager xem theo accommodationId")
    @PreAuthorize("hasAnyRole('ADMIN', 'HOST')")
    @GetMapping
    public ResponseEntity<ApiResponse<List<RefundResponseDTO>>> listRefunds(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @RequestParam(required = false) Long accommodationId,
            @RequestParam(required = false) RefundStatusEnum status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        List<RefundResponseDTO> data = refundService.listRefunds(
                userDetails.getProviderId(), accommodationId, status, page, size);
        return ResponseEntity.ok(new ApiResponse<>(true, "Lấy danh sách hoàn tiền thành công", data));
    }

    @Operation(summary = "Phê duyệt hoàn tất hoàn tiền (Chỉ Admin)", description = "Chuyển Refund -> COMPLETED và Payment -> REFUNDED")
    @PreAuthorize("hasRole('ADMIN')")
    @PatchMapping("/{refundId}/approve")
    public ResponseEntity<ApiResponse<RefundResponseDTO>> approveRefund(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @PathVariable Long refundId) {
        RefundResponseDTO res = refundService.approveRefund(userDetails.getProviderId(), refundId);
        return ResponseEntity.ok(new ApiResponse<>(true, "Phê duyệt hoàn tiền thành công", res));
    }
}
