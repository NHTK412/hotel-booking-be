package com.example.hotelbooking.controller;

import java.math.BigDecimal;
import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.example.hotelbooking.dto.common.PagedResponse;
import com.example.hotelbooking.dto.voucher.GiftVoucherRequestDTO;
import com.example.hotelbooking.dto.voucher.GiftVoucherResponseDTO;
import com.example.hotelbooking.dto.voucher.SaveVoucherWalletRequestDTO;
import com.example.hotelbooking.dto.voucher.UserVoucherWalletItemDTO;
import com.example.hotelbooking.dto.voucher.VoucherRequestDTO;
import com.example.hotelbooking.dto.voucher.VoucherResponseDTO;
import com.example.hotelbooking.dto.voucher.VoucherValidateRequestDTO;
import com.example.hotelbooking.dto.voucher.VoucherValidateResponseDTO;
import com.example.hotelbooking.enums.StatusEnum;
import com.example.hotelbooking.security.CustomUserDetails;
import com.example.hotelbooking.service.VoucherService;
import com.example.hotelbooking.util.ApiResponse;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@Tag(name = "12. Khuyến Mãi & Voucher (Vouchers)", description = "API quản lý, tra cứu và xác thực mã khuyến mãi toàn sàn (PLATFORM) và cấp cơ sở (ACCOMMODATION)")
@RestController
@RequestMapping("/vouchers")
@RequiredArgsConstructor
public class VoucherController {

    private final VoucherService voucherService;

    @Operation(summary = "Danh sách voucher công khai còn hiệu lực (Public)", description = "Trả về các voucher đang hoạt động, còn hạn và còn lượt dùng (lọc thêm theo accommodationId nếu có)")
    @GetMapping
    public ResponseEntity<ApiResponse<PagedResponse<VoucherResponseDTO>>> listAvailableVouchers(
            @RequestParam(required = false) Long accommodationId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        PagedResponse<VoucherResponseDTO> data = voucherService.listAvailableVouchers(accommodationId, page, size);
        return ResponseEntity.ok(new ApiResponse<>(true, "Lấy danh sách voucher khả dụng thành công", data));
    }

    @Operation(summary = "Kiểm tra & tính số tiền giảm của mã voucher (Customer/User)", description = "Xác thực điều kiện áp dụng, hạn mức tối thiểu, quota và trả về số tiền được giảm dự kiến")
    @PostMapping("/validate")
    public ResponseEntity<ApiResponse<VoucherValidateResponseDTO>> validateVoucher(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @Valid @RequestBody VoucherValidateRequestDTO request) {
        VoucherValidateResponseDTO res = voucherService.validateVoucher(userDetails.getProviderId(), request);
        return ResponseEntity.ok(new ApiResponse<>(true, "Kiểm tra mã voucher thành công", res));
    }

    @Operation(summary = "Danh sách voucher trong ví của khách hàng (Customer)", description = "Trả về các mã đã lưu hoặc được tặng, hỗ trợ lọc theo cơ sở lưu trú và kiểm tra điều kiện đơn hàng")
    @GetMapping("/wallet")
    public ResponseEntity<ApiResponse<List<UserVoucherWalletItemDTO>>> getMyVoucherWallet(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @RequestParam(required = false) Long accommodationId,
            @RequestParam(required = false) BigDecimal orderAmount) {
        List<UserVoucherWalletItemDTO> data = voucherService.getMyVoucherWallet(
                userDetails.getProviderId(), accommodationId, orderAmount);
        return ResponseEntity.ok(new ApiResponse<>(true, "Lấy ví voucher thành công", data));
    }

    @Operation(summary = "Lưu mã voucher vào ví khách hàng (Customer)", description = "Nhập mã để lưu vào ví voucher cá nhân (idempotent)")
    @PostMapping("/wallet/save")
    public ResponseEntity<ApiResponse<UserVoucherWalletItemDTO>> saveVoucherToWallet(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @Valid @RequestBody SaveVoucherWalletRequestDTO request) {
        UserVoucherWalletItemDTO saved = voucherService.saveVoucherToWallet(
                userDetails.getProviderId(), request.getCode());
        return ResponseEntity.ok(new ApiResponse<>(true, "Đã lưu mã khuyến mãi vào ví voucher", saved));
    }

    @Operation(summary = "Tặng voucher vào ví khách hàng (Admin & Manager)", description = "Phát mã voucher cho toàn bộ khách hàng hoặc danh sách email cụ thể kèm thông báo")
    @PreAuthorize("hasAnyRole('ADMIN', 'HOST')")
    @PostMapping("/{id}/gift")
    public ResponseEntity<ApiResponse<GiftVoucherResponseDTO>> giftVoucher(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @PathVariable Long id,
            @Valid @RequestBody GiftVoucherRequestDTO request) {
        GiftVoucherResponseDTO res = voucherService.giftVoucherToUsers(
                userDetails.getProviderId(), id, request);
        return ResponseEntity.ok(new ApiResponse<>(true, "Tặng voucher thành công", res));
    }

    @Operation(summary = "Danh sách voucher quản trị (Admin & Manager)", description = "Admin xem toàn bộ hoặc lọc theo accommodationId/isDeleted; Manager xem voucher thuộc cơ sở mình quản lý")
    @PreAuthorize("hasAnyRole('ADMIN', 'HOST')")
    @GetMapping("/manage")
    public ResponseEntity<ApiResponse<PagedResponse<VoucherResponseDTO>>> listManagedVouchers(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @RequestParam(required = false) Long accommodationId,
            @RequestParam(defaultValue = "false") boolean isDeleted,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        PagedResponse<VoucherResponseDTO> data = voucherService.listManagedVouchers(
                userDetails.getProviderId(), accommodationId, isDeleted, page, size);
        return ResponseEntity.ok(new ApiResponse<>(true, "Lấy danh sách voucher quản trị thành công", data));
    }

    @Operation(summary = "Tạo mới voucher (Admin tạo PLATFORM, Manager tạo ACCOMMODATION)")
    @PreAuthorize("hasAnyRole('ADMIN', 'HOST')")
    @PostMapping
    public ResponseEntity<ApiResponse<VoucherResponseDTO>> createVoucher(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @Valid @RequestBody VoucherRequestDTO request) {
        VoucherResponseDTO created = voucherService.createVoucher(userDetails.getProviderId(), request);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(new ApiResponse<>(true, "Tạo voucher thành công", created));
    }

    @Operation(summary = "Cập nhật thông tin voucher (Admin & Manager)")
    @PreAuthorize("hasAnyRole('ADMIN', 'HOST')")
    @PutMapping("/{id}")
    public ResponseEntity<ApiResponse<VoucherResponseDTO>> updateVoucher(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @PathVariable Long id,
            @Valid @RequestBody VoucherRequestDTO request) {
        VoucherResponseDTO updated = voucherService.updateVoucher(userDetails.getProviderId(), id, request);
        return ResponseEntity.ok(new ApiResponse<>(true, "Cập nhật voucher thành công", updated));
    }

    @Operation(summary = "Cập nhật trạng thái ACTIVE/INACTIVE của voucher (Admin & Manager)")
    @PreAuthorize("hasAnyRole('ADMIN', 'HOST')")
    @PatchMapping("/{id}/status")
    public ResponseEntity<ApiResponse<VoucherResponseDTO>> updateVoucherStatus(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @PathVariable Long id,
            @RequestParam StatusEnum status) {
        VoucherResponseDTO updated = voucherService.updateVoucherStatus(userDetails.getProviderId(), id, status);
        return ResponseEntity.ok(new ApiResponse<>(true, "Cập nhật trạng thái voucher thành công", updated));
    }

    @Operation(summary = "Xóa mềm voucher (Chặn xóa nếu đã có lượt sử dụng)")
    @PreAuthorize("hasAnyRole('ADMIN', 'HOST')")
    @DeleteMapping("/{id}")
    public ResponseEntity<ApiResponse<Void>> deleteVoucher(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @PathVariable Long id) {
        voucherService.deleteVoucher(userDetails.getProviderId(), id);
        return ResponseEntity.ok(new ApiResponse<>(true, "Xóa voucher thành công", null));
    }

    @Operation(summary = "Khôi phục voucher đã xóa mềm (Admin & Manager)")
    @PreAuthorize("hasAnyRole('ADMIN', 'HOST')")
    @PatchMapping("/{id}/restore")
    public ResponseEntity<ApiResponse<VoucherResponseDTO>> restoreVoucher(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @PathVariable Long id) {
        VoucherResponseDTO restored = voucherService.restoreVoucher(userDetails.getProviderId(), id);
        return ResponseEntity.ok(new ApiResponse<>(true, "Khôi phục voucher thành công", restored));
    }
}
