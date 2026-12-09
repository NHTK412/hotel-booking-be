package com.example.hotelbooking.service;

import java.security.SecureRandom;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.security.crypto.codec.Hex;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import com.example.hotelbooking.dto.auth.AuthLoginDTO;
import com.example.hotelbooking.dto.auth.AuthRegisterDTO;
import com.example.hotelbooking.dto.auth.AuthResponseDTO;
import com.example.hotelbooking.dto.auth.OauthLoginDTO;
import com.example.hotelbooking.dto.auth.RefreshTokenRequestDTO;
import com.example.hotelbooking.dto.auth.ResetPasswordRequestDTO;
import com.example.hotelbooking.enums.AuthProviderTypeEnum;
import com.example.hotelbooking.enums.GenderEnum;
import com.example.hotelbooking.enums.StatusEnum;
import com.example.hotelbooking.enums.UserRoleEnum;
import com.example.hotelbooking.exception.BadRequestException;
import com.example.hotelbooking.exception.ConflictException;
import com.example.hotelbooking.exception.InvalidCredentialsException;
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
import com.example.hotelbooking.util.EmailTemplateBuilder;
import com.example.hotelbooking.storage.StorageService;

import jakarta.transaction.Transactional;

@Service
public class AuthService {

    private static final int OTP_MAX_VERIFY_ATTEMPTS = 5;
    private static final long OTP_TTL_MINUTES = 5L;
    private static final long RESET_TOKEN_TTL_MINUTES = 5L;

    private final UserRepository userRepository;
    private final UserAuthProviderRepository userAuthProviderRepository;
    private final JwtUtil jwtUtil;
    private final PasswordEncoder passwordEncoder;
    private final SecureRandom secureRandom = new SecureRandom();
    private final RedisTemplate<String, String> redisTemplate;
    private final MailService mailService;
    private final FirebaseTokenVerifier firebaseTokenVerifier;
    private final AuthRateLimiter authRateLimiter;
    private final SessionTokenManager sessionTokenManager;

    public AuthService(
            UserRepository userRepository,
            UserAuthProviderRepository userAuthProviderRepository,
            JwtUtil jwtUtil,
            PasswordEncoder passwordEncoder,
            RedisTemplate<String, String> redisTemplate,
            MailService mailService,
            FirebaseTokenVerifier firebaseTokenVerifier,
            AuthRateLimiter authRateLimiter,
            SessionTokenManager sessionTokenManager) {
        this.userRepository = userRepository;
        this.userAuthProviderRepository = userAuthProviderRepository;
        this.jwtUtil = jwtUtil;
        this.passwordEncoder = passwordEncoder;
        this.redisTemplate = redisTemplate;
        this.mailService = mailService;
        this.firebaseTokenVerifier = firebaseTokenVerifier;
        this.authRateLimiter = authRateLimiter;
        this.sessionTokenManager = sessionTokenManager;
    }

    @Transactional
    public AuthResponseDTO login(AuthLoginDTO loginDTO) {
        return login(loginDTO, "default");
    }

    @Transactional
    public AuthResponseDTO login(AuthLoginDTO loginDTO, String deviceId) {
        String normalizedEmail = loginDTO.getEmail().trim();
        authRateLimiter.ensureLoginNotLocked(normalizedEmail);

        UserAuthProvider userAuthProvider = userAuthProviderRepository
                .findByTypeAndProviderUserId(AuthProviderTypeEnum.LOCAL, normalizedEmail)
                .orElseThrow(() -> {
                    authRateLimiter.recordFailedLogin(normalizedEmail);
                    return new InvalidCredentialsException("Invalid email or password");
                });

        User user = userAuthProvider.getUser();
        ensureAccountActive(user);

        if (!passwordEncoder.matches(loginDTO.getPassword(), userAuthProvider.getPassword())) {
            authRateLimiter.recordFailedLogin(normalizedEmail);
            throw new InvalidCredentialsException("Invalid email or password");
        }

        authRateLimiter.clearFailedLogins(normalizedEmail);
        return buildAuthResponse(user, userAuthProvider.getProviderUserId(), deviceId);
    }

    @Transactional
    public AuthResponseDTO oauthLogin(OauthLoginDTO oauthLoginDTO) {
        return oauthLogin(oauthLoginDTO, null);
    }

    @Transactional
    public AuthResponseDTO oauthLogin(OauthLoginDTO oauthLoginDTO, String headerDeviceId) {
        if (oauthLoginDTO == null
                || oauthLoginDTO.getProvider() == null
                || oauthLoginDTO.getProvider() == AuthProviderTypeEnum.LOCAL) {
            throw new InvalidCredentialsException("Invalid OAuth provider");
        }

        VerifiedOAuthIdentity verified = firebaseTokenVerifier.verifyIdToken(oauthLoginDTO.getIdToken());
        String uid = verified.uid();
        String email = verified.email();
        String name = (verified.name() != null && !verified.name().isBlank())
                ? verified.name()
                : (oauthLoginDTO.getName() != null && !oauthLoginDTO.getName().isBlank() ? oauthLoginDTO.getName() : "User");
        String avatarUrl = (verified.picture() != null && !verified.picture().isBlank())
                ? verified.picture()
                : StorageService.DEFAULT_AVATAR_KEY;

        Optional<UserAuthProvider> userAuthProviderOptional = userAuthProviderRepository
                .findByTypeAndProviderUserId(oauthLoginDTO.getProvider(), uid);

        final User user;
        final UserAuthProvider userAuthProvider;

        if (userAuthProviderOptional.isEmpty()) {
            User existingUser = (verified.emailVerified() && email != null && !email.isBlank())
                    ? userRepository.findByEmail(email).orElse(null)
                    : null;

            if (existingUser != null) {
                if (existingUser.getRole() != UserRoleEnum.ROLE_CUSTOMER) {
                    throw new com.example.hotelbooking.exception.AccessDeniedException(
                            "Only customer accounts can log in using OAuth. Host and Admin must log in with password.");
                }
                user = existingUser;
            } else {
                user = new User();
                user.setName(name);
                user.setRole(UserRoleEnum.ROLE_CUSTOMER);
                user.setEmail(email != null ? email : "");
                user.setPhone("");
                user.setIsActive(true);
                user.setGender(GenderEnum.OTHER);
                user.setAvatarUrl(avatarUrl);
                userRepository.save(user);
            }

            userAuthProvider = new UserAuthProvider();
            userAuthProvider.setType(oauthLoginDTO.getProvider());
            userAuthProvider.setProviderUserId(uid);
            userAuthProvider.setUser(user);
            userAuthProviderRepository.save(userAuthProvider);
        } else {
            userAuthProvider = userAuthProviderOptional.get();
            user = userAuthProvider.getUser();

            if (user.getRole() != UserRoleEnum.ROLE_CUSTOMER) {
                throw new com.example.hotelbooking.exception.AccessDeniedException(
                        "Only customer accounts can log in using OAuth. Host and Admin must log in with password.");
            }
        }

        ensureAccountActive(user);
        String effectiveDeviceId = (oauthLoginDTO.getDeviceId() != null && !oauthLoginDTO.getDeviceId().isBlank())
                ? oauthLoginDTO.getDeviceId()
                : headerDeviceId;
        return buildAuthResponse(user, userAuthProvider.getProviderUserId(), effectiveDeviceId);
    }

    @Transactional
    public AuthResponseDTO register(AuthRegisterDTO registerDTO) {
        return register(registerDTO, "default");
    }

    @Transactional
    public AuthResponseDTO register(AuthRegisterDTO registerDTO, String deviceId) {
        String normalizedEmail = registerDTO.getEmail() != null ? registerDTO.getEmail().trim() : "";
        if (userRepository.findByEmail(normalizedEmail).isPresent()) {
            throw new ConflictException("Email is already in use");
        }

        verifyAndConsumeRegisterOtp(normalizedEmail, registerDTO.getOtp());

        User newUser = new User();
        newUser.setName(registerDTO.getName());
        newUser.setEmail(normalizedEmail);
        newUser.setPhone(registerDTO.getPhone());
        newUser.setRole(UserRoleEnum.ROLE_CUSTOMER);
        newUser.setIsActive(true);
        newUser.setGender(GenderEnum.OTHER);
        newUser.setAvatarUrl(StorageService.DEFAULT_AVATAR_KEY);

        userRepository.save(newUser);

        UserAuthProvider userAuthProvider = new UserAuthProvider();
        userAuthProvider.setType(AuthProviderTypeEnum.LOCAL);
        userAuthProvider.setProviderUserId(normalizedEmail);
        userAuthProvider.setPassword(passwordEncoder.encode(registerDTO.getPassword()));
        userAuthProvider.setUser(newUser);

        userAuthProviderRepository.save(userAuthProvider);

        return buildAuthResponse(newUser, newUser.getEmail(), deviceId);
    }

    private void verifyAndConsumeRegisterOtp(String email, String otp) {
        if (otp == null || !otp.matches("^\\d{6}$")) {
            throw new BadRequestException("Mã OTP xác thực phải gồm đúng 6 chữ số.");
        }
        String lowerEmail = email.toLowerCase();
        String otpKey = "otp:register::" + lowerEmail;
        String attemptsKey = "otp:register:attempts::" + lowerEmail;

        String cachedOtp = redisTemplate.opsForValue().get(otpKey);
        if (cachedOtp == null) {
            throw new InvalidCredentialsException("Mã OTP đăng ký không tồn tại hoặc đã hết hạn. Vui lòng yêu cầu mã mới.");
        }

        if (!cachedOtp.equals(otp)) {
            Long attempts = redisTemplate.opsForValue().increment(attemptsKey);
            if (attempts != null && attempts == 1L) {
                redisTemplate.expire(attemptsKey, OTP_TTL_MINUTES, TimeUnit.MINUTES);
            }
            if (attempts != null && attempts >= OTP_MAX_VERIFY_ATTEMPTS) {
                redisTemplate.delete(otpKey);
                redisTemplate.delete(attemptsKey);
                throw new InvalidCredentialsException(
                        "Bạn đã nhập sai mã OTP quá 5 lần. Mã hiện tại đã bị vô hiệu hóa, vui lòng yêu cầu mã mới.");
            }
            int remaining = OTP_MAX_VERIFY_ATTEMPTS - (attempts != null ? attempts.intValue() : 1);
            throw new InvalidCredentialsException("Mã OTP chưa chính xác (còn " + remaining + " lần thử).");
        }

        redisTemplate.delete(otpKey);
        redisTemplate.delete(attemptsKey);
    }

    @Transactional
    public Boolean sendOtp(String email) {
        return sendOtp(email, "RESET_PASSWORD");
    }

    @Transactional
    public Boolean sendOtp(String email, String purpose) {
        if (email == null || email.isBlank()) {
            throw new BadRequestException("Email không được để trống");
        }
        String normalizedEmail = email.trim();
        boolean isRegister = "REGISTER".equalsIgnoreCase(purpose);

        if (isRegister) {
            if (userRepository.findByEmail(normalizedEmail).isPresent()
                    || userAuthProviderRepository.findByProviderUserId(normalizedEmail).isPresent()) {
                throw new ConflictException("Email đã được đăng ký trong hệ thống.");
            }
            authRateLimiter.checkAndSetOtpCooldown(normalizedEmail);

            String otp = String.format("%06d", secureRandom.nextInt(1_000_000));
            String lowerEmail = normalizedEmail.toLowerCase();
            String otpKey = "otp:register::" + lowerEmail;
            String attemptsKey = "otp:register:attempts::" + lowerEmail;

            redisTemplate.delete(attemptsKey);
            redisTemplate.opsForValue().set(otpKey, otp, OTP_TTL_MINUTES, TimeUnit.MINUTES);

            mailService.sendEmail(
                    normalizedEmail,
                    "Mã xác thực đăng ký tài khoản — VnTravel",
                    EmailTemplateBuilder.buildRegisterOtpHtml(otp, (int) OTP_TTL_MINUTES));
            return true;
        }

        UserAuthProvider userAuthProvider = userAuthProviderRepository
                .findByTypeAndProviderUserId(AuthProviderTypeEnum.LOCAL, normalizedEmail)
                .orElseThrow(() -> new InvalidCredentialsException("Email not registered"));

        ensureAccountActive(userAuthProvider.getUser());
        authRateLimiter.checkAndSetOtpCooldown(normalizedEmail);

        String otp = String.format("%06d", secureRandom.nextInt(1_000_000));
        String otpKey = "otp::" + userAuthProvider.getProviderUserId().toLowerCase();
        String attemptsKey = "otp:attempts::" + userAuthProvider.getProviderUserId().toLowerCase();

        redisTemplate.delete(attemptsKey);
        redisTemplate.opsForValue().set(otpKey, otp, OTP_TTL_MINUTES, TimeUnit.MINUTES);

        mailService.sendEmail(
                normalizedEmail,
                "Mã xác thực khôi phục mật khẩu — VnTravel",
                EmailTemplateBuilder.buildResetPasswordOtpHtml(otp, (int) OTP_TTL_MINUTES));
        return true;
    }

    @Transactional
    public Map<String, Object> verifyOtp(String email, String otp) {
        if (email == null || email.isBlank() || otp == null || !otp.matches("^\\d{6}$")) {
            throw new BadRequestException("Mã OTP phải gồm đúng 6 chữ số.");
        }
        String normalizedEmail = email.trim();
        String lowerEmail = normalizedEmail.toLowerCase();
        String otpKey = "otp::" + lowerEmail;
        String attemptsKey = "otp:attempts::" + lowerEmail;

        String cachedOtp = redisTemplate.opsForValue().get(otpKey);
        if (cachedOtp == null) {
            throw new InvalidCredentialsException("Mã OTP không tồn tại hoặc đã hết hạn.");
        }

        if (!cachedOtp.equals(otp)) {
            Long attempts = redisTemplate.opsForValue().increment(attemptsKey);
            if (attempts != null && attempts == 1L) {
                redisTemplate.expire(attemptsKey, OTP_TTL_MINUTES, TimeUnit.MINUTES);
            }
            if (attempts != null && attempts >= OTP_MAX_VERIFY_ATTEMPTS) {
                redisTemplate.delete(otpKey);
                redisTemplate.delete(attemptsKey);
                throw new InvalidCredentialsException(
                        "Bạn đã nhập sai mã OTP quá 5 lần. Mã hiện tại đã bị vô hiệu hóa, vui lòng yêu cầu mã mới.");
            }
            return Map.of(
                    "isValid", false,
                    "remainingAttempts", OTP_MAX_VERIFY_ATTEMPTS - (attempts != null ? attempts.intValue() : 1));
        }

        UserAuthProvider userAuthProvider = userAuthProviderRepository
                .findByTypeAndProviderUserId(AuthProviderTypeEnum.LOCAL, normalizedEmail)
                .orElseThrow(() -> new InvalidCredentialsException("Invalid email or password"));
        ensureAccountActive(userAuthProvider.getUser());

        redisTemplate.delete(otpKey);
        redisTemplate.delete(attemptsKey);

        byte[] tokenBytes = new byte[32];
        secureRandom.nextBytes(tokenBytes);
        String resetToken = new String(Hex.encode(tokenBytes));
        redisTemplate.opsForValue().set(
                "pwd_reset::" + resetToken,
                userAuthProvider.getProviderUserId(),
                RESET_TOKEN_TTL_MINUTES,
                TimeUnit.MINUTES);

        Map<String, Object> responseData = new HashMap<>();
        responseData.put("isValid", true);
        responseData.put("resetToken", resetToken);
        responseData.put("expiresInSeconds", RESET_TOKEN_TTL_MINUTES * 60);
        return responseData;
    }

    @Transactional
    public AuthResponseDTO refreshToken(RefreshTokenRequestDTO requestDTO) {
        if (requestDTO == null || requestDTO.getRefreshToken() == null || requestDTO.getRefreshToken().isBlank()) {
            throw new InvalidCredentialsException("Refresh token is required");
        }
        return refreshTokenByValue(requestDTO.getRefreshToken());
    }

    @Transactional
    public AuthResponseDTO refreshTokenByValue(String rawRefreshToken) {
        if (rawRefreshToken == null || rawRefreshToken.isBlank()) {
            throw new InvalidCredentialsException("Refresh token is required");
        }

        RotatedSession rotated = sessionTokenManager.rotateRefreshToken(rawRefreshToken);
        Long userId = rotated.userId();

        User user = userRepository.findById(userId)
                .orElseThrow(() -> new InvalidCredentialsException("User account not found"));

        if (Boolean.TRUE.equals(user.getIsDeleted())
                || user.getIsActive() == null
                || !user.getIsActive()
                || user.getStatus() == StatusEnum.INACTIVE) {
            sessionTokenManager.revokeAllUserSessions(userId);
            throw new InvalidCredentialsException("User account is inactive");
        }

        String providerUserId = userAuthProviderRepository.findByUser_Id(userId).stream()
                .findFirst()
                .map(UserAuthProvider::getProviderUserId)
                .orElse(user.getEmail());

        String accessToken = jwtUtil.generateToken(providerUserId, user.getRole(), user.getId(), rotated.deviceId());

        return AuthResponseDTO.builder()
                .email(user.getEmail())
                .role(user.getRole())
                .accessToken(accessToken)
                .refreshToken(rotated.newRefreshToken())
                .expiresIn(jwtUtil.getExpirationMs())
                .userId(user.getId())
                .build();
    }

    @Transactional
    public Boolean logout(RefreshTokenRequestDTO requestDTO) {
        return logout(requestDTO != null ? requestDTO.getRefreshToken() : null, null);
    }

    @Transactional
    public Boolean logout(String rawRefreshToken, String bearerAccessToken) {
        if (rawRefreshToken != null && !rawRefreshToken.isBlank()) {
            sessionTokenManager.revokeByRefreshToken(rawRefreshToken);
        }
        if (bearerAccessToken != null && !bearerAccessToken.isBlank() && jwtUtil.isTokenValid(bearerAccessToken)) {
            String jti = jwtUtil.getJti(bearerAccessToken);
            long remainingMs = jwtUtil.getRemainingValidityMs(bearerAccessToken);
            sessionTokenManager.blacklistAccessToken(jti, remainingMs);
        }
        return true;
    }

    @Transactional
    public Boolean logoutAllDevices(Long userId, String bearerAccessToken) {
        sessionTokenManager.revokeAllUserSessions(userId);
        if (bearerAccessToken != null && !bearerAccessToken.isBlank() && jwtUtil.isTokenValid(bearerAccessToken)) {
            sessionTokenManager.blacklistAccessToken(
                    jwtUtil.getJti(bearerAccessToken),
                    jwtUtil.getRemainingValidityMs(bearerAccessToken));
        }
        return true;
    }

    @Transactional
    public Boolean resetPassword(ResetPasswordRequestDTO requestDTO) {
        if (requestDTO == null || requestDTO.getResetToken() == null || requestDTO.getResetToken().isBlank()) {
            throw new BadRequestException("Reset token không được để trống.");
        }
        String resetKey = "pwd_reset::" + requestDTO.getResetToken().trim();
        String email = redisTemplate.opsForValue().get(resetKey);
        if (email == null || email.isBlank()) {
            throw new InvalidCredentialsException("Phiên đặt lại mật khẩu không hợp lệ hoặc đã hết hạn.");
        }

        redisTemplate.delete(resetKey);

        UserAuthProvider userAuthProvider = userAuthProviderRepository
                .findByTypeAndProviderUserId(AuthProviderTypeEnum.LOCAL, email)
                .orElseThrow(() -> new InvalidCredentialsException("Email not registered"));

        User user = userAuthProvider.getUser();
        ensureAccountActive(user);

        userAuthProvider.setPassword(passwordEncoder.encode(requestDTO.getNewPassword()));
        userAuthProviderRepository.save(userAuthProvider);

        sessionTokenManager.revokeAllUserSessions(user.getId());
        authRateLimiter.clearFailedLogins(email);
        return true;
    }

    private AuthResponseDTO buildAuthResponse(User user, String providerUserId, String deviceId) {
        String safeDevice = (deviceId == null || deviceId.isBlank()) ? "default" : deviceId.trim();
        String accessToken = jwtUtil.generateToken(providerUserId, user.getRole(), user.getId(), safeDevice);
        String refreshToken = sessionTokenManager.issueRefreshToken(user.getId(), safeDevice);

        return AuthResponseDTO.builder()
                .email(user.getEmail())
                .role(user.getRole())
                .accessToken(accessToken)
                .refreshToken(refreshToken)
                .expiresIn(jwtUtil.getExpirationMs())
                .userId(user.getId())
                .build();
    }

    private void ensureAccountActive(User user) {
        if (user == null || Boolean.TRUE.equals(user.getIsDeleted())) {
            throw new InvalidCredentialsException("Tài khoản đã bị xóa hoặc không tồn tại");
        }
        if (user.getIsActive() == null || !user.getIsActive() || user.getStatus() == StatusEnum.INACTIVE) {
            throw new InvalidCredentialsException("User account is inactive");
        }
    }
}
