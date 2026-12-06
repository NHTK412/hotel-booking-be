package com.example.hotelbooking.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.example.hotelbooking.dto.device.DeviceRegistrationRequest;
import com.example.hotelbooking.exception.AccessDeniedException;
import com.example.hotelbooking.security.CustomUserDetails;
import com.example.hotelbooking.service.DeviceService;
import com.example.hotelbooking.util.ApiResponse;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@Tag(name = "8. Thiết Bị & Thông Báo Đẩy (Devices & Push Notifications)", description = "Các API đăng ký mã thiết bị Firebase Cloud Messaging (FCM), làm mới và hủy đăng ký thiết bị")
@RestController
@RequestMapping("/devices")
@RequiredArgsConstructor
public class DeviceController {

    private final DeviceService deviceService;

    @Operation(summary = "Đăng ký thiết bị nhận thông báo FCM (Đã đăng nhập)", description = "Lưu mã FCM Token gắn chặt với tài khoản đang đăng nhập")
    @PostMapping("/register")
    public ResponseEntity<ApiResponse<Boolean>> registerDevice(
            @AuthenticationPrincipal CustomUserDetails customerUserDetails,
            @Valid @RequestBody DeviceRegistrationRequest request) {
        if (customerUserDetails == null) {
            throw new AccessDeniedException("Yêu cầu đăng nhập hợp lệ.");
        }
        Boolean result = deviceService.registerDevice(customerUserDetails.getProviderId(), request);
        return ResponseEntity.ok(new ApiResponse<>(true, "Đăng ký thiết bị thành công", result));
    }

    @Operation(summary = "Làm mới mã FCM Token (Đã đăng nhập)", description = "Cập nhật mã FCM Token mới cho chính thiết bị của tài khoản đang đăng nhập")
    @PostMapping("/refresh")
    public ResponseEntity<ApiResponse<Boolean>> refreshDevice(
            @AuthenticationPrincipal CustomUserDetails customerUserDetails,
            @Valid @RequestBody DeviceRegistrationRequest request) {
        if (customerUserDetails == null) {
            throw new AccessDeniedException("Yêu cầu đăng nhập hợp lệ.");
        }
        Boolean result = deviceService.refreshDevice(customerUserDetails.getProviderId(), request);
        return ResponseEntity.ok(new ApiResponse<>(true, "Làm mới mã thiết bị thành công", result));
    }

    @Operation(summary = "Hủy đăng ký thiết bị nhận thông báo FCM khi đăng xuất (Đã đăng nhập)", description = "Xóa mã FCM Token của thiết bị thuộc tài khoản đang đăng nhập")
    @DeleteMapping("/{deviceId}")
    public ResponseEntity<ApiResponse<Void>> unregisterDevice(
            @AuthenticationPrincipal CustomUserDetails customerUserDetails,
            @PathVariable("deviceId") String deviceId) {
        if (customerUserDetails == null) {
            throw new AccessDeniedException("Yêu cầu đăng nhập hợp lệ.");
        }
        deviceService.unregisterDevice(customerUserDetails.getProviderId(), deviceId);
        return ResponseEntity.ok(new ApiResponse<>(true, "Hủy đăng ký thiết bị thành công", null));
    }
}
