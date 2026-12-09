package com.example.hotelbooking.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.example.hotelbooking.dto.common.PagedResponse;
import com.example.hotelbooking.dto.wallet.CreateWithdrawalRequestDTO;
import com.example.hotelbooking.dto.wallet.SendWithdrawalOtpRequestDTO;
import com.example.hotelbooking.dto.wallet.SendWithdrawalOtpResponseDTO;
import com.example.hotelbooking.dto.wallet.WalletDTO;
import com.example.hotelbooking.dto.wallet.WalletTransactionDTO;
import com.example.hotelbooking.dto.wallet.WithdrawalRequestDTO;
import com.example.hotelbooking.security.CustomUserDetails;
import com.example.hotelbooking.service.WalletService;
import com.example.hotelbooking.util.ApiResponse;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@Tag(name = "17. Ví Nội Bộ & Rút Tiền (Wallets)", description = "API quản lý Ví Khách hàng, Ví Cơ sở lưu trú (Escrow vs Khả dụng), sổ cái bất biến và yêu cầu rút tiền 2 bước")
@RestController
@RequestMapping("/wallets")
@RequiredArgsConstructor
public class WalletController {

    private final WalletService walletService;

    @Operation(summary = "Xem thông tin Ví Khách hàng (Khách hàng)")
    @PreAuthorize("hasRole('CUSTOMER')")
    @GetMapping("/me")
    public ResponseEntity<ApiResponse<WalletDTO>> getMyWallet(
            @AuthenticationPrincipal CustomUserDetails userDetails) {
        WalletDTO data = walletService.getCustomerWallet(userDetails.getProviderId());
        return ResponseEntity.ok(new ApiResponse<>(true, "Lấy thông tin ví khách hàng thành công", data));
    }

    @Operation(summary = "Xem lịch sử giao dịch sổ cái Ví Khách hàng (Khách hàng)")
    @PreAuthorize("hasRole('CUSTOMER')")
    @GetMapping("/me/transactions")
    public ResponseEntity<ApiResponse<PagedResponse<WalletTransactionDTO>>> getMyTransactions(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        PagedResponse<WalletTransactionDTO> data = walletService.getCustomerTransactions(
                userDetails.getProviderId(), page, size);
        return ResponseEntity.ok(new ApiResponse<>(true, "Lấy lịch sử giao dịch ví thành công", data));
    }

    @Operation(summary = "Tạo yêu cầu rút tiền từ Ví Khách hàng (Khách hàng)")
    @PreAuthorize("hasRole('CUSTOMER')")
    @PostMapping("/me/withdrawals")
    public ResponseEntity<ApiResponse<WithdrawalRequestDTO>> createMyWithdrawal(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @Valid @RequestBody CreateWithdrawalRequestDTO req) {
        WithdrawalRequestDTO data = walletService.createCustomerWithdrawal(userDetails.getProviderId(), req);
        return ResponseEntity.ok(new ApiResponse<>(true, "Tạo yêu cầu rút tiền thành công", data));
    }

    @Operation(summary = "Xem lịch sử yêu cầu rút tiền của Khách hàng (Khách hàng)")
    @PreAuthorize("hasRole('CUSTOMER')")
    @GetMapping("/me/withdrawals")
    public ResponseEntity<ApiResponse<PagedResponse<WithdrawalRequestDTO>>> getMyWithdrawals(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        PagedResponse<WithdrawalRequestDTO> data = walletService.listCustomerWithdrawals(
                userDetails.getProviderId(), page, size);
        return ResponseEntity.ok(new ApiResponse<>(true, "Lấy danh sách yêu cầu rút tiền thành công", data));
    }

    @Operation(summary = "Xem Ví Cơ sở lưu trú — Tạm giữ Escrow & Khả dụng (Host / Manager / Admin)")
    @PreAuthorize("hasAnyRole('HOST', 'MANAGER', 'ADMIN')")
    @GetMapping("/accommodations/{accommodationId}")
    public ResponseEntity<ApiResponse<WalletDTO>> getAccommodationWallet(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @PathVariable Long accommodationId) {
        WalletDTO data = walletService.getAccommodationWallet(userDetails.getProviderId(), accommodationId);
        return ResponseEntity.ok(new ApiResponse<>(true, "Lấy thông tin ví cơ sở lưu trú thành công", data));
    }

    @Operation(summary = "Xem lịch sử sổ cái Ví Cơ sở lưu trú (Host / Manager / Admin)")
    @PreAuthorize("hasAnyRole('HOST', 'MANAGER', 'ADMIN')")
    @GetMapping("/accommodations/{accommodationId}/transactions")
    public ResponseEntity<ApiResponse<PagedResponse<WalletTransactionDTO>>> getAccommodationTransactions(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @PathVariable Long accommodationId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        PagedResponse<WalletTransactionDTO> data = walletService.getAccommodationTransactions(
                userDetails.getProviderId(), accommodationId, page, size);
        return ResponseEntity.ok(new ApiResponse<>(true, "Lấy sổ cái ví cơ sở lưu trú thành công", data));
    }

    @Operation(summary = "Gửi mã OTP 6 chữ số qua Email để xác nhận yêu cầu rút tiền (Customer / Host / Admin)")
    @PreAuthorize("hasAnyRole('CUSTOMER', 'HOST', 'ADMIN')")
    @PostMapping("/withdrawals/send-otp")
    public ResponseEntity<ApiResponse<SendWithdrawalOtpResponseDTO>> sendWithdrawalOtp(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @Valid @RequestBody(required = false) SendWithdrawalOtpRequestDTO req) {
        SendWithdrawalOtpResponseDTO data = walletService.sendWithdrawalOtp(userDetails.getProviderId(), req);
        return ResponseEntity.ok(new ApiResponse<>(true, "Đã gửi mã OTP xác nhận rút tiền về email của bạn", data));
    }

    @Operation(summary = "Tạo yêu cầu rút tiền từ Ví Cơ sở lưu trú (Chỉ Chủ khách sạn / Admin)")
    @PreAuthorize("hasAnyRole('HOST', 'ADMIN')")
    @PostMapping("/accommodations/{accommodationId}/withdrawals")
    public ResponseEntity<ApiResponse<WithdrawalRequestDTO>> createAccommodationWithdrawal(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @PathVariable Long accommodationId,
            @Valid @RequestBody CreateWithdrawalRequestDTO req) {
        WithdrawalRequestDTO data = walletService.createAccommodationWithdrawal(
                userDetails.getProviderId(), accommodationId, req);
        return ResponseEntity.ok(new ApiResponse<>(true, "Tạo yêu cầu rút tiền cơ sở lưu trú thành công", data));
    }

    @Operation(summary = "Xem lịch sử yêu cầu rút tiền của Cơ sở lưu trú (Host / Manager / Admin)")
    @PreAuthorize("hasAnyRole('HOST', 'MANAGER', 'ADMIN')")
    @GetMapping("/accommodations/{accommodationId}/withdrawals")
    public ResponseEntity<ApiResponse<PagedResponse<WithdrawalRequestDTO>>> getAccommodationWithdrawals(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @PathVariable Long accommodationId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        PagedResponse<WithdrawalRequestDTO> data = walletService.listAccommodationWithdrawals(
                userDetails.getProviderId(), accommodationId, page, size);
        return ResponseEntity.ok(new ApiResponse<>(true, "Lấy danh sách yêu cầu rút tiền cơ sở thành công", data));
    }
}
