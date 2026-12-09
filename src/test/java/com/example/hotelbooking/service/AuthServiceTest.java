package com.example.hotelbooking.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import com.example.hotelbooking.dto.auth.AuthLoginDTO;
import com.example.hotelbooking.dto.auth.AuthRegisterDTO;
import com.example.hotelbooking.dto.auth.AuthResponseDTO;
import com.example.hotelbooking.dto.auth.OauthLoginDTO;
import com.example.hotelbooking.dto.auth.RefreshTokenRequestDTO;
import com.example.hotelbooking.dto.auth.ResetPasswordRequestDTO;
import com.example.hotelbooking.enums.AuthProviderTypeEnum;
import com.example.hotelbooking.enums.UserRoleEnum;
import com.example.hotelbooking.exception.ConflictException;
import com.example.hotelbooking.exception.InvalidCredentialsException;
import com.example.hotelbooking.exception.InvalidRefreshTokenException;
import com.example.hotelbooking.model.User;
import com.example.hotelbooking.model.UserAuthProvider;
import com.example.hotelbooking.repository.UserAuthProviderRepository;
import com.example.hotelbooking.repository.UserRepository;
import com.example.hotelbooking.security.AuthRateLimiter;
import com.example.hotelbooking.security.FirebaseTokenVerifier;
import com.example.hotelbooking.security.FirebaseTokenVerifier.VerifiedOAuthIdentity;
import com.example.hotelbooking.security.SessionTokenManager;
import com.example.hotelbooking.security.SessionTokenManager.RotatedSession;
import com.example.hotelbooking.security.jwt.JwtUtil;

@ExtendWith(MockitoExtension.class)
@DisplayName("Unit Tests for AuthService")
class AuthServiceTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private UserAuthProviderRepository userAuthProviderRepository;

    @Mock
    private JwtUtil jwtUtil;

    @Spy
    private PasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    @Mock
    private RedisTemplate<String, String> redisTemplate;

    @Mock
    private ValueOperations<String, String> valueOperations;

    @Mock
    private MailService mailService;

    @Mock
    private FirebaseTokenVerifier firebaseTokenVerifier;

    @Mock
    private AuthRateLimiter authRateLimiter;

    @Mock
    private SessionTokenManager sessionTokenManager;

    @InjectMocks
    private AuthService authService;

    private User mockUser;
    private UserAuthProvider mockAuthProvider;

    @BeforeEach
    void setUp() {
        mockUser = new User();
        mockUser.setId(1L);
        mockUser.setName("Nguyen Van A");
        mockUser.setEmail("customer@gmail.com");
        mockUser.setPhone("0912345678");
        mockUser.setRole(UserRoleEnum.ROLE_CUSTOMER);
        mockUser.setIsActive(true);

        mockAuthProvider = new UserAuthProvider();
        mockAuthProvider.setId(10L);
        mockAuthProvider.setType(AuthProviderTypeEnum.LOCAL);
        mockAuthProvider.setProviderUserId("customer@gmail.com");
        mockAuthProvider.setPassword(passwordEncoder.encode("password123"));
        mockAuthProvider.setUser(mockUser);
    }

    @Nested
    @DisplayName("User Registration Tests")
    class RegisterTests {

        @Test
        @DisplayName("Đăng ký thành công khi OTP hợp lệ: Xác thực & tiêu thụ OTP Redis, tạo User, cấp phát multi-device tokens")
        void testRegister_Success() {
            AuthRegisterDTO registerDTO = new AuthRegisterDTO();
            registerDTO.setName("Nguyen Van B");
            registerDTO.setEmail("newuser@gmail.com");
            registerDTO.setPassword("Secret123!");
            registerDTO.setPhone("0987654321");
            registerDTO.setOtp("654321");

            when(userRepository.findByEmail("newuser@gmail.com")).thenReturn(Optional.empty());
            when(redisTemplate.opsForValue()).thenReturn(valueOperations);
            when(valueOperations.get("otp:register::newuser@gmail.com")).thenReturn("654321");
            when(jwtUtil.generateToken(eq("newuser@gmail.com"), eq(UserRoleEnum.ROLE_CUSTOMER), any(), eq("default")))
                    .thenReturn("mock-access-token");
            when(jwtUtil.getExpirationMs()).thenReturn(900000L);
            when(sessionTokenManager.issueRefreshToken(any(), eq("default"))).thenReturn("mock-rt");

            AuthResponseDTO response = authService.register(registerDTO);

            assertNotNull(response);
            assertEquals("mock-access-token", response.getAccessToken());
            assertEquals("mock-rt", response.getRefreshToken());
            assertEquals("newuser@gmail.com", response.getEmail());
            verify(redisTemplate).delete("otp:register::newuser@gmail.com");
            verify(userRepository).save(any(User.class));
            verify(userAuthProviderRepository).save(any(UserAuthProvider.class));
        }

        @Test
        @DisplayName("Đăng ký thất bại khi OTP đăng ký sai hoặc hết hạn: không tạo User trong DB")
        void testRegister_InvalidOtp_ThrowsInvalidCredentials() {
            AuthRegisterDTO registerDTO = new AuthRegisterDTO();
            registerDTO.setName("Nguyen Van B");
            registerDTO.setEmail("newuser@gmail.com");
            registerDTO.setPassword("Secret123!");
            registerDTO.setPhone("0987654321");
            registerDTO.setOtp("000000");

            when(userRepository.findByEmail("newuser@gmail.com")).thenReturn(Optional.empty());
            when(redisTemplate.opsForValue()).thenReturn(valueOperations);
            when(valueOperations.get("otp:register::newuser@gmail.com")).thenReturn("654321");
            when(valueOperations.increment("otp:register:attempts::newuser@gmail.com")).thenReturn(1L);

            assertThrows(InvalidCredentialsException.class, () -> authService.register(registerDTO));
            verify(userRepository, never()).save(any(User.class));
        }

        @Test
        @DisplayName("Gửi OTP đăng ký (purpose=REGISTER): Gửi Email HTML chứa mã 6 số khi email chưa tồn tại")
        void testSendRegisterOtp_SendsHtmlEmail() {
            when(userRepository.findByEmail("fresh@gmail.com")).thenReturn(Optional.empty());
            when(userAuthProviderRepository.findByProviderUserId("fresh@gmail.com")).thenReturn(Optional.empty());
            when(redisTemplate.opsForValue()).thenReturn(valueOperations);

            Boolean sent = authService.sendOtp("fresh@gmail.com", "REGISTER");

            assertEquals(true, sent);
            verify(valueOperations).set(eq("otp:register::fresh@gmail.com"), anyString(), eq(5L), any());
            verify(mailService).sendEmail(
                    eq("fresh@gmail.com"),
                    eq("Mã xác thực đăng ký tài khoản — VnTravel"),
                    org.mockito.ArgumentMatchers.argThat(html -> html != null && html.contains("<!DOCTYPE html>")));
        }

        @Test
        @DisplayName("Gửi OTP đăng ký thất bại khi email đã tồn tại trong hệ thống (ConflictException)")
        void testSendRegisterOtp_DuplicateEmail_ThrowsConflict() {
            when(userRepository.findByEmail("customer@gmail.com")).thenReturn(Optional.of(mockUser));

            assertThrows(ConflictException.class, () -> authService.sendOtp("customer@gmail.com", "REGISTER"));
            verify(mailService, never()).sendEmail(anyString(), anyString(), anyString());
        }

        @Test
        @DisplayName("Đăng ký thất bại khi email đã tồn tại trong hệ thống (ConflictException)")
        void testRegister_DuplicateEmail_ThrowsConflictException() {
            AuthRegisterDTO registerDTO = new AuthRegisterDTO();
            registerDTO.setEmail("customer@gmail.com");
            registerDTO.setOtp("123456");

            when(userRepository.findByEmail("customer@gmail.com")).thenReturn(Optional.of(mockUser));

            ConflictException ex = assertThrows(ConflictException.class, () -> authService.register(registerDTO));
            assertEquals("Email is already in use", ex.getMessage());
        }
    }

    @Nested
    @DisplayName("User Login Tests")
    class LoginTests {

        @Test
        @DisplayName("Đăng nhập thành công: Cấp phát Access Token kèm deviceId và Refresh Token qua SessionTokenManager")
        void testLogin_Success_IssuesDeviceSession() {
            AuthLoginDTO loginDTO = new AuthLoginDTO("customer@gmail.com", "password123");

            when(userAuthProviderRepository.findByTypeAndProviderUserId(AuthProviderTypeEnum.LOCAL, "customer@gmail.com"))
                    .thenReturn(Optional.of(mockAuthProvider));
            when(jwtUtil.generateToken("customer@gmail.com", UserRoleEnum.ROLE_CUSTOMER, 1L, "web-1"))
                    .thenReturn("mocked-access-token");
            when(jwtUtil.getExpirationMs()).thenReturn(900000L);
            when(sessionTokenManager.issueRefreshToken(1L, "web-1")).thenReturn("issued-rt");

            AuthResponseDTO response = authService.login(loginDTO, "web-1");

            assertNotNull(response);
            assertEquals("mocked-access-token", response.getAccessToken());
            assertEquals("issued-rt", response.getRefreshToken());
            assertEquals(1L, response.getUserId());
            verify(authRateLimiter).clearFailedLogins("customer@gmail.com");
        }

        @Test
        @DisplayName("Đăng nhập thất bại khi sai mật khẩu (ghi nhận failed login)")
        void testLogin_WrongPassword_ThrowsException() {
            AuthLoginDTO loginDTO = new AuthLoginDTO("customer@gmail.com", "wrong-password");

            when(userAuthProviderRepository.findByTypeAndProviderUserId(AuthProviderTypeEnum.LOCAL, "customer@gmail.com"))
                    .thenReturn(Optional.of(mockAuthProvider));

            assertThrows(InvalidCredentialsException.class, () -> authService.login(loginDTO));
            verify(authRateLimiter).recordFailedLogin("customer@gmail.com");
        }

        @Test
        @DisplayName("Đăng nhập thất bại khi tài khoản đã bị vô hiệu hóa (isActive = false)")
        void testLogin_InactiveAccount_ThrowsException() {
            AuthLoginDTO loginDTO = new AuthLoginDTO("customer@gmail.com", "password123");
            mockUser.setIsActive(false);

            when(userAuthProviderRepository.findByTypeAndProviderUserId(AuthProviderTypeEnum.LOCAL, "customer@gmail.com"))
                    .thenReturn(Optional.of(mockAuthProvider));

            InvalidCredentialsException ex = assertThrows(InvalidCredentialsException.class, () -> authService.login(loginDTO));
            assertTrue(ex.getMessage().contains("inactive"));
        }
    }

    @Nested
    @DisplayName("OAuth Login Tests")
    class OAuthTests {

        @Test
        @DisplayName("OAuth Login thành công cho khách hàng mới khi chữ ký Firebase ID Token hợp lệ")
        void testOauthLogin_NewUser_Success() {
            OauthLoginDTO dto = OauthLoginDTO.builder()
                    .provider(AuthProviderTypeEnum.GOOGLE)
                    .idToken("valid-signed-firebase-jwt")
                    .deviceId("pixel-8")
                    .name("Google User")
                    .avatarUrl("https://photo.com/avt.jpg")
                    .build();

            when(firebaseTokenVerifier.verifyIdToken("valid-signed-firebase-jwt"))
                    .thenReturn(new VerifiedOAuthIdentity(
                            "google-uid-123456",
                            "googleuser@gmail.com",
                            true,
                            "Google User",
                            "https://photo.com/avt.jpg"));
            when(userAuthProviderRepository.findByTypeAndProviderUserId(AuthProviderTypeEnum.GOOGLE, "google-uid-123456"))
                    .thenReturn(Optional.empty());
            when(userRepository.findByEmail("googleuser@gmail.com")).thenReturn(Optional.empty());
            when(jwtUtil.generateToken(eq("google-uid-123456"), eq(UserRoleEnum.ROLE_CUSTOMER), any(), eq("pixel-8")))
                    .thenReturn("oauth-access-token");
            when(jwtUtil.getExpirationMs()).thenReturn(900000L);
            when(sessionTokenManager.issueRefreshToken(any(), eq("pixel-8"))).thenReturn("oauth-rt");

            AuthResponseDTO response = authService.oauthLogin(dto);

            assertNotNull(response);
            assertEquals("oauth-access-token", response.getAccessToken());
            verify(userRepository).save(any(User.class));
            verify(userAuthProviderRepository).save(any(UserAuthProvider.class));
        }

        @Test
        @DisplayName("OAuth Login từ chối 401 khi gửi JWT giả mạo hoặc chuỗi UID thuần")
        void testOauthLogin_ForgedOrRawUid_ThrowsInvalidCredentials() {
            OauthLoginDTO forgedDto = OauthLoginDTO.builder()
                    .provider(AuthProviderTypeEnum.GOOGLE)
                    .idToken("forged-token")
                    .build();

            when(firebaseTokenVerifier.verifyIdToken(anyString()))
                    .thenThrow(new InvalidCredentialsException("OAuth ID Token không hợp lệ"));

            assertThrows(InvalidCredentialsException.class, () -> authService.oauthLogin(forgedDto));
        }
    }

    @Nested
    @DisplayName("Multi-Device Refresh Token & Logout Blacklist Tests (HBV2-9)")
    class TokenRotationTests {

        @Test
        @DisplayName("Làm mới Token thành công: Xoay vòng Refresh Token giữ nguyên deviceId")
        void testRefreshToken_Success_RotatesTokens() {
            String oldRt = "old-refresh-token-12345";
            when(sessionTokenManager.rotateRefreshToken(oldRt))
                    .thenReturn(new RotatedSession(1L, "web-1", "new-rt-67890"));
            when(userRepository.findById(1L)).thenReturn(Optional.of(mockUser));
            when(userAuthProviderRepository.findByUser_Id(1L)).thenReturn(List.of(mockAuthProvider));
            when(jwtUtil.generateToken("customer@gmail.com", UserRoleEnum.ROLE_CUSTOMER, 1L, "web-1"))
                    .thenReturn("new-access-token");
            when(jwtUtil.getExpirationMs()).thenReturn(900000L);

            AuthResponseDTO response = authService.refreshToken(new RefreshTokenRequestDTO(oldRt));

            assertEquals("new-access-token", response.getAccessToken());
            assertEquals("new-rt-67890", response.getRefreshToken());
        }

        @Test
        @DisplayName("Làm mới Token thất bại khi user bị khóa -> thu hồi toàn bộ phiên của user")
        void testRefreshToken_InactiveUser_RevokesAllSessions() {
            mockUser.setIsActive(false);
            when(sessionTokenManager.rotateRefreshToken("rt-1"))
                    .thenReturn(new RotatedSession(1L, "web-1", "rt-2"));
            when(userRepository.findById(1L)).thenReturn(Optional.of(mockUser));

            assertThrows(InvalidCredentialsException.class,
                    () -> authService.refreshToken(new RefreshTokenRequestDTO("rt-1")));
            verify(sessionTokenManager).revokeAllUserSessions(1L);
        }

        @Test
        @DisplayName("Làm mới Token bị từ chối khi phát hiện dùng lại Refresh Token cũ")
        void testRefreshToken_ReuseDetected_ThrowsException() {
            when(sessionTokenManager.rotateRefreshToken("reused-rt"))
                    .thenThrow(new InvalidRefreshTokenException("Reuse detected"));

            assertThrows(InvalidRefreshTokenException.class,
                    () -> authService.refreshTokenByValue("reused-rt"));
        }

        @Test
        @DisplayName("Đăng xuất thật: Thu hồi Refresh Token và đưa Access Token jti vào Redis Blacklist")
        void testLogout_BlacklistsAccessTokenAndRevokesRefresh() {
            when(jwtUtil.isTokenValid("live-jwt")).thenReturn(true);
            when(jwtUtil.getJti("live-jwt")).thenReturn("jti-123");
            when(jwtUtil.getRemainingValidityMs("live-jwt")).thenReturn(300_000L);

            Boolean ok = authService.logout("my-rt", "live-jwt");

            assertTrue(ok);
            verify(sessionTokenManager).revokeByRefreshToken("my-rt");
            verify(sessionTokenManager).blacklistAccessToken("jti-123", 300_000L);
        }
    }

    @Nested
    @DisplayName("OTP 6-Digit, Brute-Force Guard & Reset Password Tests (HBV2-8)")
    class OtpTests {

        @Test
        @DisplayName("Xác thực OTP đúng cấp resetToken dùng 1 lần và KHÔNG cấp Access Token")
        void testVerifyOtp_Valid6Digits_ReturnsResetTokenOnly() {
            when(redisTemplate.opsForValue()).thenReturn(valueOperations);
            when(valueOperations.get("otp::customer@gmail.com")).thenReturn("654321");
            when(userAuthProviderRepository.findByTypeAndProviderUserId(AuthProviderTypeEnum.LOCAL, "customer@gmail.com"))
                    .thenReturn(Optional.of(mockAuthProvider));

            var res = authService.verifyOtp("customer@gmail.com", "654321");

            assertEquals(true, res.get("isValid"));
            assertNotNull(res.get("resetToken"));
            assertFalse(res.containsKey("accessToken"));
        }

        @Test
        @DisplayName("Đặt lại mật khẩu thành công tự động thu hồi toàn bộ phiên cũ qua SessionTokenManager")
        void testResetPassword_RevokesAllSessions() {
            when(redisTemplate.opsForValue()).thenReturn(valueOperations);
            when(valueOperations.get("pwd_reset::token-abc")).thenReturn("customer@gmail.com");
            when(userAuthProviderRepository.findByTypeAndProviderUserId(AuthProviderTypeEnum.LOCAL, "customer@gmail.com"))
                    .thenReturn(Optional.of(mockAuthProvider));

            Boolean ok = authService.resetPassword(new ResetPasswordRequestDTO("token-abc", "NewStrongPass123"));

            assertTrue(ok);
            verify(redisTemplate).delete("pwd_reset::token-abc");
            verify(sessionTokenManager).revokeAllUserSessions(1L);
        }
    }
}
