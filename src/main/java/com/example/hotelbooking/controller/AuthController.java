package com.example.hotelbooking.controller;

import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.example.hotelbooking.dto.auth.AuthLoginDTO;
import com.example.hotelbooking.dto.auth.AuthRegisterDTO;
import com.example.hotelbooking.dto.auth.AuthResponseDTO;
import com.example.hotelbooking.dto.auth.OauthLoginDTO;
import com.example.hotelbooking.dto.auth.RefreshTokenRequestDTO;
import com.example.hotelbooking.dto.auth.ResetPasswordRequestDTO;
import com.example.hotelbooking.dto.auth.SendOtpRequestDTO;
import com.example.hotelbooking.dto.auth.VerifyOtpRequestDTO;
import com.example.hotelbooking.security.AuthRateLimiter;
import com.example.hotelbooking.service.AuthService;
import com.example.hotelbooking.util.ApiResponse;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;

@Tag(name = "1. Xác Thực & Tài Khoản (Authentication)", description = "Các API đăng nhập mật khẩu cục bộ, đăng nhập OAuth Google/Firebase, đăng ký khách hàng, gửi mã OTP 6 chữ số và đặt lại mật khẩu an toàn")
@RestController
@RequestMapping("/auth")
public class AuthController {

    private final AuthService authService;
    private final AuthRateLimiter authRateLimiter;

    public AuthController(AuthService authService, AuthRateLimiter authRateLimiter) {
        this.authService = authService;
        this.authRateLimiter = authRateLimiter;
    }

    @Operation(summary = "Đăng nhập bằng Email & Mật khẩu", description = "Dành cho Admin, Host và Customer xác thực qua email và mật khẩu cục bộ")
    @PostMapping("/login")
    public ResponseEntity<ApiResponse<AuthResponseDTO>> login(
            @Valid @RequestBody AuthLoginDTO loginDTO,
            HttpServletRequest request) {
        authRateLimiter.checkIpRateLimit("login", extractClientIp(request));
        AuthResponseDTO authResponse = authService.login(loginDTO);
        return ResponseEntity.ok(new ApiResponse<>(true, "Đăng nhập thành công", authResponse));
    }

    @Operation(summary = "Đăng nhập bằng OAuth (Google / Firebase)", description = "Dành riêng cho Khách hàng (Customer). Bắt buộc xác thực chữ ký Firebase ID Token")
    @PostMapping("/oauth")
    public ResponseEntity<ApiResponse<AuthResponseDTO>> oauthLogin(
            @Valid @RequestBody OauthLoginDTO oauthLoginDTO,
            HttpServletRequest request) {
        authRateLimiter.checkIpRateLimit("oauth", extractClientIp(request));
        AuthResponseDTO authResponse = authService.oauthLogin(oauthLoginDTO);
        return ResponseEntity.ok(new ApiResponse<>(true, "Đăng nhập OAuth thành công", authResponse));
    }

    @Operation(summary = "Đăng ký tài khoản Khách hàng mới", description = "Tạo tài khoản khách hàng thông thường bằng họ tên, email, số điện thoại và mật khẩu")
    @PostMapping("/register")
    public ResponseEntity<ApiResponse<AuthResponseDTO>> register(
            @Valid @RequestBody AuthRegisterDTO registerDTO,
            HttpServletRequest request) {
        authRateLimiter.checkIpRateLimit("register", extractClientIp(request));
        AuthResponseDTO authResponse = authService.register(registerDTO);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.created("Đăng ký tài khoản thành công", authResponse));
    }

    @Operation(summary = "Gửi mã OTP 6 chữ số qua Email", description = "Tạo mã OTP 6 số ngẫu nhiên (TTL 5 phút, cooldown gửi lại 60 giây, Redis rate limit) và gửi qua email")
    @PostMapping("/send-otp")
    public ResponseEntity<ApiResponse<Boolean>> sendOtp(
            @Valid @RequestBody SendOtpRequestDTO requestDTO,
            HttpServletRequest request) {
        authRateLimiter.checkIpRateLimit("send-otp", extractClientIp(request));
        Boolean sent = authService.sendOtp(requestDTO.getEmail());
        return ResponseEntity.ok(new ApiResponse<>(true, "Mã OTP 6 chữ số đã được gửi thành công", sent));
    }

    @Operation(summary = "Xác thực mã OTP 6 chữ số", description = "Tối đa 5 lần nhập sai; xác thực thành công chỉ cấp resetToken ngắn hạn dùng 1 lần (không cấp Access Token)")
    @PostMapping("/verify-otp")
    public ResponseEntity<ApiResponse<Map<String, Object>>> verifyOtp(
            @Valid @RequestBody VerifyOtpRequestDTO requestDTO,
            HttpServletRequest request) {
        authRateLimiter.checkIpRateLimit("verify-otp", extractClientIp(request));
        Map<String, Object> responseData = authService.verifyOtp(requestDTO.getEmail(), requestDTO.getOtp());
        return ResponseEntity.ok(new ApiResponse<>(true, "Kết quả xác thực OTP", responseData));
    }

    @Operation(summary = "Đặt lại mật khẩu mới bằng resetToken", description = "Nhận JSON Body gồm resetToken dùng 1 lần và newPassword đạt độ mạnh tối thiểu; thu hồi toàn bộ phiên cũ")
    @PostMapping("/reset-password")
    public ResponseEntity<ApiResponse<Boolean>> resetPassword(
            @Valid @RequestBody ResetPasswordRequestDTO requestDTO,
            HttpServletRequest request) {
        authRateLimiter.checkIpRateLimit("reset-password", extractClientIp(request));
        Boolean result = authService.resetPassword(requestDTO);
        return ResponseEntity.ok(new ApiResponse<>(true, "Đặt lại mật khẩu thành công", result));
    }

    @Operation(summary = "Làm mới Access Token (Token Rotation)", description = "Nhận Refresh Token còn hiệu lực, tạo Access Token mới và xoay vòng Refresh Token")
    @PostMapping("/refresh-token")
    public ResponseEntity<ApiResponse<AuthResponseDTO>> refreshToken(@Valid @RequestBody RefreshTokenRequestDTO requestDTO) {
        AuthResponseDTO authResponse = authService.refreshToken(requestDTO);
        return ResponseEntity.ok(new ApiResponse<>(true, "Làm mới token thành công", authResponse));
    }

    @Operation(summary = "Đăng xuất tài khoản", description = "Thu hồi Refresh Token và xóa phiên đăng nhập khỏi Redis")
    @PostMapping("/logout")
    public ResponseEntity<ApiResponse<Boolean>> logout(@RequestBody(required = false) RefreshTokenRequestDTO requestDTO) {
        Boolean result = authService.logout(requestDTO);
        return ResponseEntity.ok(new ApiResponse<>(true, "Đăng xuất thành công", result));
    }

    private String extractClientIp(HttpServletRequest request) {
        if (request == null) {
            return "unknown";
        }
        String xff = request.getHeader("X-Forwarded-For");
        if (xff != null && !xff.isBlank()) {
            return xff.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }
}
