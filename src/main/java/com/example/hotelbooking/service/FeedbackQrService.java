package com.example.hotelbooking.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.hotelbooking.dto.common.PagedResponse;
import com.example.hotelbooking.dto.feedback.GuestFeedbackDTO;
import com.example.hotelbooking.dto.feedback.SubmitWalkInFeedbackDTO;
import com.example.hotelbooking.enums.BookingSourceEnum;
import com.example.hotelbooking.enums.BookingStatusEnum;
import com.example.hotelbooking.enums.UserRoleEnum;
import com.example.hotelbooking.exception.AccessDeniedException;
import com.example.hotelbooking.exception.BadRequestException;
import com.example.hotelbooking.exception.ConflictException;
import com.example.hotelbooking.exception.NotFoundException;
import com.example.hotelbooking.model.Accommodation;
import com.example.hotelbooking.model.Booking;
import com.example.hotelbooking.model.FeedbackQrToken;
import com.example.hotelbooking.model.GuestFeedback;
import com.example.hotelbooking.model.User;
import com.example.hotelbooking.model.UserAuthProvider;
import com.example.hotelbooking.repository.AccommodationRepository;
import com.example.hotelbooking.repository.BookingRepository;
import com.example.hotelbooking.repository.FeedbackQrTokenRepository;
import com.example.hotelbooking.repository.GuestFeedbackRepository;
import com.example.hotelbooking.repository.UserAuthProviderRepository;
import com.example.hotelbooking.security.AccommodationAccessValidator;
import com.example.hotelbooking.security.CustomUserDetails;
import com.example.hotelbooking.util.BookingPolicyConstants;

/**
 * Service cấp và xác thực Mã QR Phản hồi nội bộ sau Checkout (Phương án A — Chống đánh giá ảo 100%).
 * Lưu tách biệt vào bảng guest_feedbacks, tuyệt đối 0% trọng số lên sao công khai của sàn.
 */
@Service
public class FeedbackQrService {

    public static final long FEEDBACK_QR_TTL_HOURS = 48;
    private static final String HMAC_ALGORITHM = "HmacSHA256";

    private final BookingRepository bookingRepository;
    private final FeedbackQrTokenRepository feedbackQrTokenRepository;
    private final GuestFeedbackRepository guestFeedbackRepository;
    private final UserAuthProviderRepository userAuthProviderRepository;
    private final AccommodationRepository accommodationRepository;
    private final String qrSecret;
    private final long minStayMinutes;

    public FeedbackQrService(
            BookingRepository bookingRepository,
            FeedbackQrTokenRepository feedbackQrTokenRepository,
            GuestFeedbackRepository guestFeedbackRepository,
            UserAuthProviderRepository userAuthProviderRepository,
            AccommodationRepository accommodationRepository,
            @Value("${checkin.qr.secret:${jwt.secret:hotel-booking-v2-qr-hmac-secret-key-2026}}") String qrSecret,
            @Value("${feedback.min-stay-minutes:120}") long minStayMinutes) {
        this.bookingRepository = bookingRepository;
        this.feedbackQrTokenRepository = feedbackQrTokenRepository;
        this.guestFeedbackRepository = guestFeedbackRepository;
        this.userAuthProviderRepository = userAuthProviderRepository;
        this.accommodationRepository = accommodationRepository;
        this.qrSecret = qrSecret;
        this.minStayMinutes = minStayMinutes;
    }

    @Transactional
    public Map<String, Object> generateFeedbackQrForBooking(String staffProviderId, Long bookingId) {
        UserAuthProvider staffAuth = userAuthProviderRepository.findByProviderUserId(staffProviderId)
                .orElseThrow(() -> new NotFoundException("User auth provider not found"));
        Booking booking = bookingRepository.findById(bookingId)
                .orElseThrow(() -> new NotFoundException("Không tìm thấy đơn đặt phòng #" + bookingId));

        Long accommodationId = booking.getRoom().getRoomType().getAccommodation().getAccommodationId();
        AccommodationAccessValidator.requireActiveStaff(staffAuth, accommodationId);

        if (booking.getBookingSource() != BookingSourceEnum.WALK_IN) {
            throw new BadRequestException("FEEDBACK_QR_WALKIN_ONLY",
                    "Mã QR phản hồi nội bộ chỉ áp dụng cho đơn đặt phòng tại quầy (Walk-in).");
        }
        if (booking.getStatus() != BookingStatusEnum.CHECKED_OUT) {
            throw new BadRequestException("BOOKING_NOT_CHECKED_OUT",
                    "Chỉ được cấp mã QR phản hồi sau khi khách đã trả phòng (CHECKED_OUT).");
        }
        if (guestFeedbackRepository.existsByBooking_BookingId(bookingId)) {
            throw new ConflictException("FEEDBACK_ALREADY_SUBMITTED",
                    "Khách hàng đã gửi phản hồi cho đơn đặt phòng này.");
        }

        // Minimum Stay Guard (>= minStayMinutes, mặc định 120 phút = 2 giờ)
        LocalDateTime inTime = booking.getActualCheckInAt() != null
                ? booking.getActualCheckInAt()
                : booking.getCheckInAt();
        LocalDateTime outTime = booking.getActualCheckOutAt() != null
                ? booking.getActualCheckOutAt()
                : LocalDateTime.now(BookingPolicyConstants.SYSTEM_ZONE_ID);
        long stayedMinutes = Duration.between(inTime, outTime).toMinutes();
        if (stayedMinutes < minStayMinutes) {
            throw new BadRequestException("MINIMUM_STAY_NOT_MET",
                    "Thời gian lưu trú thực tế (" + Math.max(0, stayedMinutes)
                            + " phút) chưa đạt tối thiểu " + minStayMinutes + " phút để cấp mã QR phản hồi.");
        }

        LocalDateTime now = LocalDateTime.now(BookingPolicyConstants.SYSTEM_ZONE_ID);
        FeedbackQrToken tokenEntity = feedbackQrTokenRepository.findByBooking_BookingId(bookingId).orElse(null);
        if (tokenEntity != null && tokenEntity.getUsedAt() != null) {
            throw new ConflictException("FEEDBACK_QR_ALREADY_USED", "Mã QR phản hồi của đơn này đã được sử dụng.");
        }
        if (tokenEntity == null) {
            tokenEntity = feedbackQrTokenRepository.save(FeedbackQrToken.builder()
                    .jti(UUID.randomUUID().toString().replace("-", ""))
                    .booking(booking)
                    .accommodationId(accommodationId)
                    .expiresAt(now.plusHours(FEEDBACK_QR_TTL_HOURS))
                    .build());
        } else if (now.isAfter(tokenEntity.getExpiresAt())) {
            tokenEntity.setJti(UUID.randomUUID().toString().replace("-", ""));
            tokenEntity.setExpiresAt(now.plusHours(FEEDBACK_QR_TTL_HOURS));
            tokenEntity = feedbackQrTokenRepository.save(tokenEntity);
        }

        long expEpochSec = tokenEntity.getExpiresAt()
                .atZone(BookingPolicyConstants.SYSTEM_ZONE_ID).toEpochSecond();
        String signedToken = buildSignedToken(tokenEntity.getJti(), bookingId, accommodationId, expEpochSec);

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("token", signedToken);
        data.put("jti", tokenEntity.getJti());
        data.put("bookingId", bookingId);
        data.put("accommodationName", booking.getRoom().getRoomType().getAccommodation().getAccommodationName());
        data.put("roomTypeName", booking.getRoom().getRoomType().getName());
        data.put("roomNumber", booking.getRoom().getName());
        data.put("customerName", booking.getCustomerName());
        data.put("expiresAt", tokenEntity.getExpiresAt());
        return data;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> verifyFeedbackToken(String rawToken) {
        ParsedFeedbackToken parsed = parseAndVerifySignature(rawToken);
        FeedbackQrToken tokenEntity = feedbackQrTokenRepository.findByBooking_BookingId(parsed.bookingId())
                .filter(t -> t.getJti().equals(parsed.jti()))
                .orElseThrow(() -> new NotFoundException("Mã QR phản hồi không tồn tại hoặc đã bị thu hồi."));

        if (tokenEntity.getUsedAt() != null || guestFeedbackRepository.existsByBooking_BookingId(parsed.bookingId())) {
            throw new ConflictException("FEEDBACK_QR_ALREADY_USED", "Mã QR phản hồi này đã được sử dụng.");
        }
        if (LocalDateTime.now(BookingPolicyConstants.SYSTEM_ZONE_ID).isAfter(tokenEntity.getExpiresAt())) {
            throw new BadRequestException("FEEDBACK_QR_EXPIRED", "Mã QR phản hồi đã hết hạn (hiệu lực 48 giờ).");
        }

        Booking b = tokenEntity.getBooking();
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("valid", true);
        data.put("bookingId", b.getBookingId());
        data.put("accommodationName", b.getRoom().getRoomType().getAccommodation().getAccommodationName());
        data.put("roomTypeName", b.getRoom().getRoomType().getName());
        data.put("roomNumber", b.getRoom().getName());
        data.put("customerName", b.getCustomerName());
        data.put("expiresAt", tokenEntity.getExpiresAt());
        return data;
    }

    @Transactional
    public GuestFeedbackDTO submitWalkInFeedback(
            SubmitWalkInFeedbackDTO req, CustomUserDetails authenticatedUser, String clientIp) {

        // Chặn cứng nhân sự cơ sở / quản trị viên tự quét gửi phản hồi
        if (authenticatedUser != null && authenticatedUser.getProviderId() != null) {
            userAuthProviderRepository.findByProviderUserId(authenticatedUser.getProviderId())
                    .map(UserAuthProvider::getUser)
                    .ifPresent(user -> {
                        UserRoleEnum role = user.getRole();
                        if (role == UserRoleEnum.ROLE_HOST || role == UserRoleEnum.ROLE_ADMIN) {
                            throw new AccessDeniedException(
                                    "Nhân sự cơ sở lưu trú hoặc quản trị viên không được phép tự gửi phản hồi thay khách hàng.");
                        }
                    });
        }

        ParsedFeedbackToken parsed = parseAndVerifySignature(req.getToken());

        FeedbackQrToken tokenEntity = feedbackQrTokenRepository.findByJtiForUpdate(parsed.jti())
                .orElseThrow(() -> new NotFoundException("Mã QR phản hồi không tồn tại."));
        if (!tokenEntity.getBooking().getBookingId().equals(parsed.bookingId())) {
            throw new BadRequestException("QR_TOKEN_INVALID", "Mã QR phản hồi không khớp với đơn đặt phòng.");
        }
        if (tokenEntity.getUsedAt() != null || guestFeedbackRepository.existsByBooking_BookingId(parsed.bookingId())) {
            throw new ConflictException("FEEDBACK_QR_ALREADY_USED", "Mã QR phản hồi này đã được sử dụng.");
        }

        LocalDateTime now = LocalDateTime.now(BookingPolicyConstants.SYSTEM_ZONE_ID);
        if (now.isAfter(tokenEntity.getExpiresAt())) {
            throw new BadRequestException("FEEDBACK_QR_EXPIRED", "Mã QR phản hồi đã hết hạn (hiệu lực 48 giờ).");
        }

        Booking booking = tokenEntity.getBooking();
        tokenEntity.setUsedAt(now);
        feedbackQrTokenRepository.save(tokenEntity);

        String customerName = (req.getCustomerName() != null && !req.getCustomerName().isBlank())
                ? req.getCustomerName().trim()
                : booking.getCustomerName();

        GuestFeedback saved = guestFeedbackRepository.save(GuestFeedback.builder()
                .booking(booking)
                .accommodationId(tokenEntity.getAccommodationId())
                .roomTypeId(booking.getRoom().getRoomType().getRoomtypeId())
                .rating(req.getRating())
                .comment(req.getComment() != null ? req.getComment().trim() : null)
                .customerName(customerName)
                .submittedIp(clientIp)
                .build());

        return toDto(saved);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> listHostFeedbacks(String providerId, Long accommodationId, int page, int size) {
        UserAuthProvider auth = userAuthProviderRepository.findByProviderUserId(providerId)
                .orElseThrow(() -> new NotFoundException("User auth provider not found"));
        AccommodationAccessValidator.requireActiveManager(auth, accommodationId);

        Page<GuestFeedback> feedbackPage = guestFeedbackRepository.findByAccommodationIdOrderByCreatedAtDesc(
                accommodationId, PageRequest.of(Math.max(0, page), Math.min(Math.max(1, size), 50)));
        Double avg = guestFeedbackRepository.averageRatingByAccommodationId(accommodationId);
        long total = guestFeedbackRepository.countByAccommodationId(accommodationId);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("averageRating", avg != null ? Math.round(avg * 10.0) / 10.0 : 0.0);
        result.put("totalCount", total);
        result.put("items", PagedResponse.from(feedbackPage.map(this::toDto)));
        return result;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> listAdminFeedbacks(String providerId, Long accommodationId, int page, int size) {
        UserAuthProvider auth = userAuthProviderRepository.findByProviderUserId(providerId)
                .orElseThrow(() -> new NotFoundException("User auth provider not found"));
        User admin = auth.getUser();
        if (admin.getRole() != UserRoleEnum.ROLE_ADMIN) {
            throw new AccessDeniedException("Chỉ Quản trị viên sàn mới có quyền xem phản hồi nội bộ toàn sàn.");
        }

        PageRequest pageable = PageRequest.of(Math.max(0, page), Math.min(Math.max(1, size), 50));
        Page<GuestFeedback> feedbackPage = (accommodationId != null)
                ? guestFeedbackRepository.findByAccommodationIdOrderByCreatedAtDesc(accommodationId, pageable)
                : guestFeedbackRepository.findAllByOrderByCreatedAtDesc(pageable);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("totalCount", feedbackPage.getTotalElements());
        result.put("items", PagedResponse.from(feedbackPage.map(this::toDto)));
        return result;
    }

    public String buildSignedToken(String jti, Long bookingId, Long accommodationId, long expEpochSec) {
        String payload = jti + ":" + bookingId + ":" + accommodationId + ":" + expEpochSec;
        String encodedPayload = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(payload.getBytes(StandardCharsets.UTF_8));
        return encodedPayload + "." + signHmac(encodedPayload);
    }

    private ParsedFeedbackToken parseAndVerifySignature(String rawToken) {
        if (rawToken == null || rawToken.isBlank() || !rawToken.contains(".")) {
            throw new BadRequestException("QR_TOKEN_INVALID", "Mã QR phản hồi không đúng định dạng.");
        }
        String[] parts = rawToken.trim().split("\\.");
        if (parts.length != 2) {
            throw new BadRequestException("QR_TOKEN_INVALID", "Mã QR phản hồi không đúng định dạng.");
        }
        String encodedPayload = parts[0];
        String providedSig = parts[1];
        String expectedSig = signHmac(encodedPayload);
        if (!MessageDigest.isEqual(
                expectedSig.getBytes(StandardCharsets.UTF_8),
                providedSig.getBytes(StandardCharsets.UTF_8))) {
            throw new BadRequestException("QR_TOKEN_INVALID", "Chữ ký mã QR phản hồi không hợp lệ hoặc đã bị giả mạo.");
        }

        String decoded;
        try {
            decoded = new String(Base64.getUrlDecoder().decode(encodedPayload), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException("QR_TOKEN_INVALID", "Nội dung mã QR phản hồi không hợp lệ.");
        }
        String[] fields = decoded.split(":");
        if (fields.length != 4) {
            throw new BadRequestException("QR_TOKEN_INVALID", "Cấu trúc dữ liệu mã QR phản hồi không hợp lệ.");
        }
        try {
            String jti = fields[0];
            long bookingId = Long.parseLong(fields[1]);
            long accId = Long.parseLong(fields[2]);
            long expEpoch = Long.parseLong(fields[3]);
            if (Instant.now().getEpochSecond() > expEpoch) {
                throw new BadRequestException("FEEDBACK_QR_EXPIRED", "Mã QR phản hồi đã hết hạn (hiệu lực 48 giờ).");
            }
            return new ParsedFeedbackToken(jti, bookingId, accId, expEpoch);
        } catch (NumberFormatException ex) {
            throw new BadRequestException("QR_TOKEN_INVALID", "Dữ liệu số trong mã QR phản hồi không hợp lệ.");
        }
    }

    private String signHmac(String data) {
        try {
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            SecretKeySpec key = new SecretKeySpec(qrSecret.getBytes(StandardCharsets.UTF_8), HMAC_ALGORITHM);
            mac.init(key);
            return Base64.getUrlEncoder().withoutPadding()
                    .encodeToString(mac.doFinal(data.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception ex) {
            throw new IllegalStateException("Không thể ký HMAC-SHA256 cho mã QR phản hồi", ex);
        }
    }

    private GuestFeedbackDTO toDto(GuestFeedback f) {
        Booking b = f.getBooking();
        String accName = accommodationRepository.findById(f.getAccommodationId())
                .map(Accommodation::getAccommodationName)
                .orElse("Cơ sở #" + f.getAccommodationId());
        String rtName = (b != null && b.getRoom() != null && b.getRoom().getRoomType() != null)
                ? b.getRoom().getRoomType().getName()
                : null;
        String roomNum = (b != null && b.getRoom() != null) ? b.getRoom().getName() : null;
        return GuestFeedbackDTO.builder()
                .feedbackId(f.getFeedbackId())
                .bookingId(b != null ? b.getBookingId() : null)
                .accommodationId(f.getAccommodationId())
                .accommodationName(accName)
                .roomTypeId(f.getRoomTypeId())
                .roomTypeName(rtName)
                .roomNumber(roomNum)
                .rating(f.getRating())
                .comment(f.getComment())
                .customerName(f.getCustomerName())
                .createdAt(f.getCreatedAt())
                .build();
    }

    private record ParsedFeedbackToken(String jti, long bookingId, long accommodationId, long expEpochSec) {
    }
}
