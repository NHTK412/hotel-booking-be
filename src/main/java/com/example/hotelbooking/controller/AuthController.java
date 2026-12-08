package com.example.hotelbooking.controller;

import java.time.Duration;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.CookieValue;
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
import com.example.hotelbooking.exception.BadRequestException;
import com.example.hotelbooking.security.AuthRateLimiter;
import com.example.hotelbooking.security.CustomUserDetails;
import com.example.hotelbooking.service.AuthService;
import com.example.hotelbooking.util.ApiResponse;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;

@Tag(name = "1. Xác Thực & Tài Khoản (Authentication)", description = "Các API đăng nhập mật khẩu cục bộ, đăng nhập OAuth Google/Firebase, đăng ký khách hàng, OTP 6 số, xoay vòng Refresh Token đa thiết bị (HttpOnly Cookie & Mobile) và thu hồi phiên")
@RestController
@RequestMapping("/auth")
public class AuthController {

    public static final String REFRESH_COOKIE_NAME = "hb_refresh_token";

    private final AuthService authService;
    private final AuthRateLimiter authRateLimiter;

    @Value("${jwt.refresh-token-expiration-ms:604800000}")
    private long refreshTokenExpirationMs = 604800000L;

    public AuthController(AuthService authService, AuthRateLimiter authRateLimiter) {
        this.authService = authService;
        this.authRateLimiter = authRateLimiter;
    }

    @Operation(summary = "Đăng nhập bằng Email & Mật khẩu", description = "Hỗ trợ đa thiết bị; cấp HttpOnly Cookie cho Web (X-Client-Platform: WEB) và JSON token cho Mobile")
    @PostMapping("/login")
    public ResponseEntity<ApiResponse<AuthResponseDTO>> login(
            @Valid @RequestBody AuthLoginDTO loginDTO,
            HttpServletRequest request) {
        authRateLimiter.checkIpRateLimit("login", extractClientIp(request));
        AuthResponseDTO authResponse = authService.login(loginDTO, extractDeviceId(request));
        return withSessionCookieIfWeb(request, authResponse, HttpStatus.OK,
                new ApiResponse<>(true, "Đăng nhập thành công", sanitizeForWebIfRequested(request, authResponse)));
    }

    @Operation(summary = "Đăng nhập bằng OAuth (Google / Firebase)", description = "Dành riêng cho Khách hàng (Customer). Bắt buộc xác thực chữ ký Firebase ID Token")
    @PostMapping("/oauth")
    public ResponseEntity<ApiResponse<AuthResponseDTO>> oauthLogin(
            @Valid @RequestBody OauthLoginDTO oauthLoginDTO,
            HttpServletRequest request) {
        authRateLimiter.checkIpRateLimit("oauth", extractClientIp(request));
        AuthResponseDTO authResponse = authService.oauthLogin(oauthLoginDTO, extractDeviceId(request));
        return withSessionCookieIfWeb(request, authResponse, HttpStatus.OK,
                new ApiResponse<>(true, "Đăng nhập OAuth thành công", sanitizeForWebIfRequested(request, authResponse)));
    }

    @Operation(summary = "Đăng ký tài khoản Khách hàng mới", description = "Tạo tài khoản khách hàng thông thường và trả mã 201 Created")
    @PostMapping("/register")
    public ResponseEntity<ApiResponse<AuthResponseDTO>> register(
            @Valid @RequestBody AuthRegisterDTO registerDTO,
            HttpServletRequest request) {
        authRateLimiter.checkIpRateLimit("register", extractClientIp(request));
        AuthResponseDTO authResponse = authService.register(registerDTO, extractDeviceId(request));
        return withSessionCookieIfWeb(request, authResponse, HttpStatus.CREATED,
                ApiResponse.created("Đăng ký tài khoản thành công", sanitizeForWebIfRequested(request, authResponse)));
    }

    @Operation(summary = "Gửi mã OTP 6 chữ số qua Email", description = "Hỗ trợ purpose=RESET_PASSWORD (mặc định) hoặc purpose=REGISTER; TTL 5 phút, cooldown gửi lại 60 giây, Redis rate limit")
    @PostMapping("/send-otp")
    public ResponseEntity<ApiResponse<Boolean>> sendOtp(
            @Valid @RequestBody SendOtpRequestDTO requestDTO,
            HttpServletRequest request) {
        authRateLimiter.checkIpRateLimit("send-otp", extractClientIp(request));
        Boolean sent = authService.sendOtp(requestDTO.getEmail(), requestDTO.getPurpose());
        return ResponseEntity.ok(new ApiResponse<>(true, "Mã OTP 6 chữ số đã được gửi thành công", sent));
    }

    @Operation(summary = "Xác thực mã OTP 6 chữ số", description = "Tối đa 5 lần nhập sai; xác thực thành công chỉ cấp resetToken ngắn hạn dùng 1 lần")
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
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, buildClearRefreshCookie(request).toString())
                .body(new ApiResponse<>(true, "Đặt lại mật khẩu thành công", result));
    }

    @Operation(summary = "Làm mới Access Token (Multi-Device Rotation & Reuse Detection)", description = "Đọc Refresh Token từ HttpOnly Cookie (Web) hoặc JSON Body (Mobile), xoay vòng token mới và phát hiện dùng lại token cũ")
    @PostMapping("/refresh-token")
    public ResponseEntity<ApiResponse<AuthResponseDTO>> refreshToken(
            @RequestBody(required = false) RefreshTokenRequestDTO requestDTO,
            @CookieValue(name = REFRESH_COOKIE_NAME, required = false) String cookieRefreshToken,
            HttpServletRequest request) {
        String tokenValue = (requestDTO != null && requestDTO.getRefreshToken() != null && !requestDTO.getRefreshToken().isBlank())
                ? requestDTO.getRefreshToken()
                : cookieRefreshToken;

        if (tokenValue == null || tokenValue.isBlank()) {
            throw new BadRequestException("Refresh token không được để trống.");
        }

        AuthResponseDTO authResponse = authService.refreshTokenByValue(tokenValue);
        return withSessionCookieIfWeb(request, authResponse, HttpStatus.OK,
                new ApiResponse<>(true, "Làm mới token thành công", sanitizeForWebIfRequested(request, authResponse)));
    }

    @Operation(summary = "Đăng xuất thiết bị hiện tại", description = "Đưa Access Token vào Redis Blacklist, thu hồi Refresh Token hiện tại và xóa HttpOnly Cookie")
    @PostMapping("/logout")
    public ResponseEntity<ApiResponse<Boolean>> logout(
            @RequestBody(required = false) RefreshTokenRequestDTO requestDTO,
            @CookieValue(name = REFRESH_COOKIE_NAME, required = false) String cookieRefreshToken,
            HttpServletRequest request) {
        String rt = (requestDTO != null && requestDTO.getRefreshToken() != null && !requestDTO.getRefreshToken().isBlank())
                ? requestDTO.getRefreshToken()
                : cookieRefreshToken;
        String bearer = extractBearerToken(request);

        Boolean result = authService.logout(rt, bearer);
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, buildClearRefreshCookie(request).toString())
                .body(new ApiResponse<>(true, "Đăng xuất thành công", result));
    }

    @Operation(summary = "Đăng xuất toàn bộ thiết bị", description = "Thu hồi mọi phiên Refresh Token và vô hiệu hóa toàn bộ Access Token đang còn hạn của người dùng")
    @PreAuthorize("isAuthenticated()")
    @PostMapping("/logout-all")
    public ResponseEntity<ApiResponse<Boolean>> logoutAll(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            HttpServletRequest request) {
        Boolean result = authService.logoutAllDevices(userDetails.getUserId(), extractBearerToken(request));
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, buildClearRefreshCookie(request).toString())
                .body(new ApiResponse<>(true, "Đã đăng xuất khỏi toàn bộ thiết bị", result));
    }

    private ResponseEntity<ApiResponse<AuthResponseDTO>> withSessionCookieIfWeb(
            HttpServletRequest request,
            AuthResponseDTO rawAuth,
            HttpStatus status,
            ApiResponse<AuthResponseDTO> body) {
        var builder = ResponseEntity.status(status);
        if (rawAuth != null && rawAuth.getRefreshToken() != null && isWebClient(request)) {
            ResponseCookie cookie = ResponseCookie.from(REFRESH_COOKIE_NAME, rawAuth.getRefreshToken())
                    .httpOnly(true)
                    .secure(isSecureRequest(request))
                    .sameSite("Lax")
                    .path("/api/auth")
                    .maxAge(Duration.ofMillis(refreshTokenExpirationMs))
                    .build();
            builder.header(HttpHeaders.SET_COOKIE, cookie.toString());
        }
        return builder.body(body);
    }

    private AuthResponseDTO sanitizeForWebIfRequested(HttpServletRequest request, AuthResponseDTO authResponse) {
        if (authResponse == null || !isWebClient(request)) {
            return authResponse;
        }
        // Web FE lưu Refresh Token trong HttpOnly Cookie -> không phơi bày refreshToken ra JS memory
        return AuthResponseDTO.builder()
                .userId(authResponse.getUserId())
                .email(authResponse.getEmail())
                .role(authResponse.getRole())
                .accessToken(authResponse.getAccessToken())
                .refreshToken(null)
                .expiresIn(authResponse.getExpiresIn())
                .build();
    }

    private ResponseCookie buildClearRefreshCookie(HttpServletRequest request) {
        return ResponseCookie.from(REFRESH_COOKIE_NAME, "")
                .httpOnly(true)
                .secure(isSecureRequest(request))
                .sameSite("Lax")
                .path("/api/auth")
                .maxAge(0)
                .build();
    }

    private boolean isWebClient(HttpServletRequest request) {
        if (request == null) return false;
        String platform = request.getHeader("X-Client-Platform");
        return platform != null && "WEB".equalsIgnoreCase(platform.trim());
    }

    private boolean isSecureRequest(HttpServletRequest request) {
        if (request == null) return false;
        String proto = request.getHeader("X-Forwarded-Proto");
        return request.isSecure() || "https".equalsIgnoreCase(proto);
    }

    private String extractDeviceId(HttpServletRequest request) {
        if (request == null) return "default";
        String dev = request.getHeader("X-Device-Id");
        if (dev != null && !dev.isBlank()) {
            return dev.trim();
        }
        return isWebClient(request) ? "web-browser" : "default";
    }

    private String extractBearerToken(HttpServletRequest request) {
        if (request == null) return null;
        String auth = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (auth != null && auth.startsWith("Bearer ")) {
            return auth.substring(7).trim();
        }
        return null;
    }

    private String extractClientIp(HttpServletRequest request) {
        if (request == null) return "unknown";
        String xff = request.getHeader("X-Forwarded-For");
        if (xff != null && !xff.isBlank()) {
            return xff.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }
}
