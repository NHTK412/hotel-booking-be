package com.example.hotelbooking.controller;

import java.util.Map;

import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.example.hotelbooking.dto.common.PagedResponse;
import com.example.hotelbooking.dto.wallet.CommissionSettingDTO;
import com.example.hotelbooking.dto.wallet.WithdrawalRequestDTO;
import com.example.hotelbooking.enums.WithdrawalStatusEnum;
import com.example.hotelbooking.security.CustomUserDetails;
import com.example.hotelbooking.service.WalletService;
import com.example.hotelbooking.util.ApiResponse;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@Tag(name = "18. Quản Trị Ví, Duyệt Rút Tiền & Hoa Hồng Sàn (Admin)", description = "API cho Quản trị viên sàn duyệt/từ chối yêu cầu rút tiền kèm chứng từ MinIO và cấu hình động % hoa hồng sàn")
@RestController
@RequestMapping("/admin/wallets")
@PreAuthorize("hasRole('ADMIN')")
@RequiredArgsConstructor
public class AdminWalletController {

    private final WalletService walletService;

    @Operation(summary = "Danh sách yêu cầu rút tiền toàn sàn (Admin)")
    @GetMapping("/withdrawals")
    public ResponseEntity<ApiResponse<PagedResponse<WithdrawalRequestDTO>>> listWithdrawals(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @RequestParam(required = false) WithdrawalStatusEnum status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        PagedResponse<WithdrawalRequestDTO> data = walletService.listAdminWithdrawals(
                userDetails.getProviderId(), status, page, size);
        return ResponseEntity.ok(new ApiResponse<>(true, "Lấy danh sách yêu cầu rút tiền thành công", data));
    }

    @Operation(summary = "Phê duyệt yêu cầu rút tiền kèm ảnh chứng từ chuyển khoản MinIO (Admin)")
    @PutMapping(value = "/withdrawals/{withdrawalId}/approve", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ApiResponse<WithdrawalRequestDTO>> approveWithdrawal(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @PathVariable Long withdrawalId,
            @RequestParam(required = false) String adminNote,
            @RequestPart(value = "proofImage", required = false) MultipartFile proofImage) {
        WithdrawalRequestDTO data = walletService.approveWithdrawal(
                userDetails.getProviderId(), withdrawalId, adminNote, proofImage);
        return ResponseEntity.ok(new ApiResponse<>(true, "Phê duyệt yêu cầu rút tiền thành công", data));
    }

    @Operation(summary = "Từ chối yêu cầu rút tiền và hoàn số dư về ví khả dụng (Admin)")
    @PutMapping("/withdrawals/{withdrawalId}/reject")
    public ResponseEntity<ApiResponse<WithdrawalRequestDTO>> rejectWithdrawal(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @PathVariable Long withdrawalId,
            @RequestBody Map<String, String> body) {
        String reason = body != null ? body.get("adminNote") : null;
        WithdrawalRequestDTO data = walletService.rejectWithdrawal(
                userDetails.getProviderId(), withdrawalId, reason);
        return ResponseEntity.ok(new ApiResponse<>(true, "Đã từ chối yêu cầu rút tiền và hoàn lại số dư", data));
    }

    @Operation(summary = "Xem cấu hình tỷ lệ phần trăm hoa hồng sàn hiện tại (Admin)")
    @GetMapping("/settings/commission")
    public ResponseEntity<ApiResponse<CommissionSettingDTO>> getCommissionSetting() {
        return ResponseEntity.ok(new ApiResponse<>(true, "Lấy cấu hình hoa hồng sàn thành công",
                walletService.getCommissionSetting()));
    }

    @Operation(summary = "Cập nhật động tỷ lệ phần trăm hoa hồng sàn 0% - 50% (Admin)")
    @PutMapping("/settings/commission")
    public ResponseEntity<ApiResponse<CommissionSettingDTO>> updateCommissionSetting(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @Valid @RequestBody CommissionSettingDTO req) {
        CommissionSettingDTO data = walletService.updateCommissionSetting(
                userDetails.getProviderId(), req.getCommissionPercent());
        return ResponseEntity.ok(new ApiResponse<>(true, "Cập nhật tỷ lệ hoa hồng sàn thành công", data));
    }
}
