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
import com.example.hotelbooking.enums.AuthProviderTypeEnum;
import com.example.hotelbooking.enums.GenderEnum;
import com.example.hotelbooking.enums.StatusEnum;
import com.example.hotelbooking.enums.UserRoleEnum;
import com.example.hotelbooking.exception.ConflictException;
import com.example.hotelbooking.exception.InvalidCredentialsException;
import com.example.hotelbooking.model.User;
import com.example.hotelbooking.model.UserAuthProvider;
import com.example.hotelbooking.repository.UserAuthProviderRepository;
import com.example.hotelbooking.repository.UserRepository;
import com.example.hotelbooking.security.FirebaseTokenVerifier;
import com.example.hotelbooking.security.FirebaseTokenVerifier.VerifiedOAuthIdentity;
import com.example.hotelbooking.security.jwt.JwtUtil;

import jakarta.transaction.Transactional;

@Service
public class AuthService {

    private final UserRepository userRepository;
    private final UserAuthProviderRepository userAuthProviderRepository;
    private final JwtUtil jwtUtil;
    private final PasswordEncoder passwordEncoder;
    private final SecureRandom secureRandom = new SecureRandom();
    private final RedisTemplate<String, String> redisTemplate;
    private final MailService mailService;
    private final FirebaseTokenVerifier firebaseTokenVerifier;

    public AuthService(
            UserRepository userRepository,
            UserAuthProviderRepository userAuthProviderRepository,
            JwtUtil jwtUtil,
            PasswordEncoder passwordEncoder,
            RedisTemplate<String, String> redisTemplate,
            MailService mailService,
            FirebaseTokenVerifier firebaseTokenVerifier) {
        this.userRepository = userRepository;
        this.userAuthProviderRepository = userAuthProviderRepository;
        this.jwtUtil = jwtUtil;
        this.passwordEncoder = passwordEncoder;
        this.redisTemplate = redisTemplate;
        this.mailService = mailService;
        this.firebaseTokenVerifier = firebaseTokenVerifier;
    }

    @Transactional
    public AuthResponseDTO login(AuthLoginDTO loginDTO) {
        UserAuthProvider userAuthProvider = userAuthProviderRepository
                .findByTypeAndProviderUserId(AuthProviderTypeEnum.LOCAL, loginDTO.getEmail())
                .orElseThrow(() -> new InvalidCredentialsException("Invalid email or password"));

        User user = userAuthProvider.getUser();

        if (Boolean.TRUE.equals(user.getIsDeleted())) {
            throw new InvalidCredentialsException("Tài khoản đã bị xóa hoặc không tồn tại");
        }

        if (user.getIsActive() == null || !user.getIsActive() || user.getStatus() == StatusEnum.INACTIVE) {
            throw new InvalidCredentialsException("User account is inactive");
        }

        if (!passwordEncoder.matches(loginDTO.getPassword(), userAuthProvider.getPassword())) {
            throw new InvalidCredentialsException("Invalid email or password");
        }

        return buildAuthResponse(user, userAuthProvider.getProviderUserId());
    }

    @Transactional
    public AuthResponseDTO oauthLogin(OauthLoginDTO oauthLoginDTO) {
        if (oauthLoginDTO == null
                || oauthLoginDTO.getProvider() == null
                || oauthLoginDTO.getProvider() == AuthProviderTypeEnum.LOCAL) {
            throw new InvalidCredentialsException("Invalid OAuth provider");
        }

        // Bắt buộc xác thực chữ ký mật mã & kiểm tra thu hồi qua Firebase Admin SDK (tuyệt đối không fallback decode Base64)
        VerifiedOAuthIdentity verified = firebaseTokenVerifier.verifyIdToken(oauthLoginDTO.getIdToken());
        String uid = verified.uid();
        String email = verified.email();
        String name = (verified.name() != null && !verified.name().isBlank())
                ? verified.name()
                : (oauthLoginDTO.getName() != null && !oauthLoginDTO.getName().isBlank() ? oauthLoginDTO.getName() : "User");
        String avatarUrl = (verified.picture() != null && !verified.picture().isBlank())
                ? verified.picture()
                : "avt.png";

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

        if (Boolean.TRUE.equals(user.getIsDeleted())) {
            throw new InvalidCredentialsException("Tài khoản đã bị xóa hoặc không tồn tại");
        }

        if (user.getIsActive() == null || !user.getIsActive() || user.getStatus() == StatusEnum.INACTIVE) {
            throw new InvalidCredentialsException("User account is inactive");
        }

        return buildAuthResponse(user, userAuthProvider.getProviderUserId());
    }

    @Transactional
    public AuthResponseDTO register(AuthRegisterDTO registerDTO) {
        if (userRepository.findByEmail(registerDTO.getEmail()).isPresent()) {
            throw new ConflictException("Email is already in use");
        }

        User newUser = new User();
        newUser.setName(registerDTO.getName());
        newUser.setEmail(registerDTO.getEmail());
        newUser.setPhone(registerDTO.getPhone());
        newUser.setRole(UserRoleEnum.ROLE_CUSTOMER);
        newUser.setIsActive(true);
        newUser.setGender(GenderEnum.OTHER);
        newUser.setAvatarUrl("avt.png");

        userRepository.save(newUser);

        UserAuthProvider userAuthProvider = new UserAuthProvider();
        userAuthProvider.setType(AuthProviderTypeEnum.LOCAL);
        userAuthProvider.setProviderUserId(registerDTO.getEmail());

        userAuthProvider.setPassword(passwordEncoder.encode(registerDTO.getPassword()));
        userAuthProvider.setUser(newUser);

        userAuthProviderRepository.save(userAuthProvider);

        return buildAuthResponse(newUser, newUser.getEmail());
    }

    @Transactional
    public Boolean sendOtp(String email) {
        UserAuthProvider userAuthProvider = userAuthProviderRepository
                .findByTypeAndProviderUserId(AuthProviderTypeEnum.LOCAL, email)
                .orElseThrow(() -> new InvalidCredentialsException("Email not registered"));

        String otp = String.format("%04d", secureRandom.nextInt(10000));
        redisTemplate.opsForValue().set("otp::" + userAuthProvider.getProviderUserId(), otp, 5, TimeUnit.MINUTES);

        mailService.sendEmail(email, "Your OTP Code", "Your OTP code is: " + otp);
        return true;
    }

    @Transactional
    public Map<String, Object> verifyOtp(String email, String otp) {
        String cachedOtp = redisTemplate.opsForValue().get("otp::" + email);

        if (cachedOtp != null && cachedOtp.equals(otp)) {
            redisTemplate.delete("otp::" + email);

            UserAuthProvider userAuthProvider = userAuthProviderRepository
                    .findByTypeAndProviderUserId(AuthProviderTypeEnum.LOCAL, email)
                    .orElseThrow(() -> new InvalidCredentialsException("Invalid email or password"));

            AuthResponseDTO authResponse = buildAuthResponse(userAuthProvider.getUser(),
                    userAuthProvider.getProviderUserId());

            Map<String, Object> responseData = new HashMap<>();
            responseData.put("isValid", true);
            responseData.put("userId", authResponse.getUserId());
            responseData.put("accessToken", authResponse.getAccessToken());
            responseData.put("refreshToken", authResponse.getRefreshToken());
            responseData.put("expiresIn", authResponse.getExpiresIn());
            return responseData;
        }

        return Map.of("isValid", false);
    }

    @Transactional
    public AuthResponseDTO refreshToken(RefreshTokenRequestDTO requestDTO) {
        if (requestDTO == null || requestDTO.getRefreshToken() == null || requestDTO.getRefreshToken().isBlank()) {
            throw new InvalidCredentialsException("Refresh token is required");
        }

        String incomingRefreshToken = requestDTO.getRefreshToken().trim();
        String userIdStr = redisTemplate.opsForValue().get("RT::" + incomingRefreshToken);

        if (userIdStr == null || userIdStr.isBlank()) {
            throw new InvalidCredentialsException("Invalid or expired refresh token");
        }

        Long userId;
        try {
            userId = Long.valueOf(userIdStr);
        } catch (NumberFormatException e) {
            redisTemplate.delete("RT::" + incomingRefreshToken);
            throw new InvalidCredentialsException("Invalid refresh token payload");
        }

        User user = userRepository.findById(userId)
                .orElseThrow(() -> new InvalidCredentialsException("User account not found"));

        if (user.getIsActive() == null || !user.getIsActive()) {
            redisTemplate.delete("RT::" + incomingRefreshToken);
            redisTemplate.delete("RT_USER::" + userId);
            throw new InvalidCredentialsException("User account is inactive");
        }

        // Token Rotation: Thu hồi Refresh Token cũ đã sử dụng
        redisTemplate.delete("RT::" + incomingRefreshToken);

        // Lấy providerUserId của user (mặc định ưu tiên provider đầu tiên hoặc email)
        String providerUserId = userAuthProviderRepository.findByUser_Id(userId).stream()
                .findFirst()
                .map(UserAuthProvider::getProviderUserId)
                .orElse(user.getEmail());

        // Cấp cặp token mới và lưu vào Redis
        return buildAuthResponse(user, providerUserId);
    }

    @Transactional
    public Boolean logout(RefreshTokenRequestDTO requestDTO) {
        if (requestDTO != null && requestDTO.getRefreshToken() != null && !requestDTO.getRefreshToken().isBlank()) {
            String incomingRefreshToken = requestDTO.getRefreshToken().trim();
            String userIdStr = redisTemplate.opsForValue().get("RT::" + incomingRefreshToken);
            redisTemplate.delete("RT::" + incomingRefreshToken);
            if (userIdStr != null && !userIdStr.isBlank()) {
                redisTemplate.delete("RT_USER::" + userIdStr);
            }
        }
        return true;
    }

    private AuthResponseDTO buildAuthResponse(User user, String providerUserId) {
        String accessToken = jwtUtil.generateToken(providerUserId, user.getRole());

        byte[] refreshTokenBytes = new byte[50];
        secureRandom.nextBytes(refreshTokenBytes);
        String refreshToken = new String(Hex.encode(refreshTokenBytes));

        // Token Rotation: Xóa Refresh Token cũ của user trong Redis nếu có
        String oldRefreshToken = redisTemplate.opsForValue().get("RT_USER::" + user.getId());
        if (oldRefreshToken != null) {
            redisTemplate.delete("RT::" + oldRefreshToken);
        }

        // Lưu Refresh Token mới vào Redis với TTL 7 ngày
        redisTemplate.opsForValue().set("RT::" + refreshToken, String.valueOf(user.getId()), 7, TimeUnit.DAYS);
        redisTemplate.opsForValue().set("RT_USER::" + user.getId(), refreshToken, 7, TimeUnit.DAYS);

        return AuthResponseDTO.builder()
                .email(user.getEmail())
                .role(user.getRole())
                .accessToken(accessToken)
                .refreshToken(refreshToken)
                .expiresIn(jwtUtil.getExpirationMs())
                .userId(user.getId())
                .build();
    }

    @Transactional
    public Boolean resetPassword(String email, String newPassword) {
        UserAuthProvider userAuthProvider = userAuthProviderRepository
                .findByTypeAndProviderUserId(AuthProviderTypeEnum.LOCAL, email)
                .orElseThrow(() -> new InvalidCredentialsException("Email not registered"));

        String code = passwordEncoder.encode(newPassword);

        userAuthProvider.setPassword(code);
        userAuthProviderRepository.save(userAuthProvider);
        return true;
    }
}
