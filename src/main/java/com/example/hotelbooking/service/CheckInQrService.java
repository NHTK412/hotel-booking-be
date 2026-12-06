package com.example.hotelbooking.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.hotelbooking.dto.booking.BookingDetailDTO;
import com.example.hotelbooking.enums.BookingStatusEnum;
import com.example.hotelbooking.enums.UserRoleEnum;
import com.example.hotelbooking.exception.AccessDeniedException;
import com.example.hotelbooking.exception.BadRequestException;
import com.example.hotelbooking.exception.NotFoundException;
import com.example.hotelbooking.model.Booking;
import com.example.hotelbooking.model.UserAuthProvider;
import com.example.hotelbooking.repository.BookingRepository;
import com.example.hotelbooking.repository.UserAuthProviderRepository;
import com.example.hotelbooking.security.AccommodationAccessValidator;
import com.example.hotelbooking.statemachine.BookingStateMachine;

@Service
public class CheckInQrService {

    public static final long CHECKIN_QR_HMAC_TTL_HOURS = 24;
    private static final String HMAC_ALGORITHM = "HmacSHA256";

    private final BookingRepository bookingRepository;
    private final UserAuthProviderRepository userAuthProviderRepository;
    private final String qrSecret;

    @Autowired(required = false)
    private AuditLogService auditLogService;

    public CheckInQrService(
            BookingRepository bookingRepository,
            UserAuthProviderRepository userAuthProviderRepository,
            @Value("${checkin.qr.secret:${jwt.secret:hotel-booking-v2-qr-hmac-secret-key-2026}}") String qrSecret) {
        this.bookingRepository = bookingRepository;
        this.userAuthProviderRepository = userAuthProviderRepository;
        this.qrSecret = qrSecret;
    }

    public String generateTokenForBooking(Booking booking) {
        return generateTokenForBooking(booking, Instant.now().plusSeconds(CHECKIN_QR_HMAC_TTL_HOURS * 3600));
    }

    public String generateTokenForBooking(Booking booking, Instant expiresAt) {
        if (booking == null || booking.getBookingId() == null) {
            throw new BadRequestException("Thông tin đơn đặt phòng không hợp lệ.");
        }
        if (booking.getStatus() != BookingStatusEnum.CONFIRMED) {
            throw new BadRequestException("QR_NOT_AVAILABLE",
                    "Chỉ cấp mã QR Check-in cho đơn đặt phòng đã xác nhận (CONFIRMED).");
        }
        Long accommodationId = booking.getRoom().getRoomType().getAccommodation().getAccommodationId();
        String payload = booking.getBookingId() + ":" + accommodationId + ":" + expiresAt.getEpochSecond();
        String encodedPayload = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(payload.getBytes(StandardCharsets.UTF_8));
        String signature = signHmac(encodedPayload);
        return encodedPayload + "." + signature;
    }

    @Transactional(readOnly = true)
    public String getQrTokenForUser(String providerId, Long bookingId) {
        UserAuthProvider auth = userAuthProviderRepository.findByProviderUserId(providerId)
                .orElseThrow(() -> new NotFoundException("User auth provider not found"));
        Booking booking = bookingRepository.findById(bookingId)
                .orElseThrow(() -> new NotFoundException("Booking not found"));

        UserRoleEnum role = auth.getUser().getRole();
        if (role == UserRoleEnum.ROLE_CUSTOMER) {
            if (booking.getUser() == null || !booking.getUser().getId().equals(auth.getUser().getId())) {
                throw new AccessDeniedException("Bạn không có quyền lấy mã QR của đơn đặt phòng này.");
            }
        } else if (role == UserRoleEnum.ROLE_HOST) {
            Long accId = booking.getRoom().getRoomType().getAccommodation().getAccommodationId();
            AccommodationAccessValidator.requireActiveStaff(auth, accId);
        }

        return generateTokenForBooking(booking);
    }

    @Transactional
    public BookingDetailDTO checkInByQr(String providerId, String token) {
        if (token == null || token.isBlank() || !token.contains(".")) {
            throw new BadRequestException("QR_TOKEN_INVALID", "Mã QR Check-in không đúng định dạng.");
        }
        String[] parts = token.trim().split("\\.");
        if (parts.length != 2) {
            throw new BadRequestException("QR_TOKEN_INVALID", "Mã QR Check-in không đúng định dạng.");
        }

        String encodedPayload = parts[0];
        String providedSignature = parts[1];
        String expectedSignature = signHmac(encodedPayload);

        if (!MessageDigest.isEqual(
                expectedSignature.getBytes(StandardCharsets.UTF_8),
                providedSignature.getBytes(StandardCharsets.UTF_8))) {
            throw new BadRequestException("QR_TOKEN_INVALID", "Chữ ký mã QR Check-in không hợp lệ hoặc đã bị giả mạo.");
        }

        String decodedPayload;
        try {
            decodedPayload = new String(Base64.getUrlDecoder().decode(encodedPayload), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException("QR_TOKEN_INVALID", "Nội dung mã QR Check-in không hợp lệ.");
        }

        String[] fields = decodedPayload.split(":");
        if (fields.length != 3) {
            throw new BadRequestException("QR_TOKEN_INVALID", "Cấu trúc dữ liệu mã QR không hợp lệ.");
        }

        long bookingId;
        long tokenAccId;
        long expEpochSec;
        try {
            bookingId = Long.parseLong(fields[0]);
            tokenAccId = Long.parseLong(fields[1]);
            expEpochSec = Long.parseLong(fields[2]);
        } catch (NumberFormatException ex) {
            throw new BadRequestException("QR_TOKEN_INVALID", "Dữ liệu số trong mã QR không hợp lệ.");
        }

        if (Instant.now().getEpochSecond() > expEpochSec) {
            throw new BadRequestException("QR_TOKEN_EXPIRED", "Mã QR Check-in đã hết hạn (TTL 24 giờ).");
        }

        UserAuthProvider staffAuth = userAuthProviderRepository.findByProviderUserId(providerId)
                .orElseThrow(() -> new NotFoundException("User auth provider not found"));

        Booking booking = bookingRepository.findById(bookingId)
                .orElseThrow(() -> new NotFoundException("Không tìm thấy đơn đặt phòng #" + bookingId));

        Long actualAccId = booking.getRoom().getRoomType().getAccommodation().getAccommodationId();
        if (!actualAccId.equals(tokenAccId)) {
            throw new BadRequestException("QR_ACCOMMODATION_MISMATCH", "Mã QR không khớp với cơ sở lưu trú của đơn đặt phòng.");
        }

        // Xác thực nhân viên lễ tân / quản lý thuộc đúng cơ sở lưu trú (Admin bypass)
        AccommodationAccessValidator.requireActiveStaff(staffAuth, actualAccId);

        BookingStateMachine.validateTransition(booking.getStatus(), BookingStatusEnum.CHECKED_IN);
        BookingStatusEnum oldStatus = booking.getStatus();
        booking.setStatus(BookingStatusEnum.CHECKED_IN);
        bookingRepository.save(booking);

        if (auditLogService != null) {
            Long actorId = staffAuth.getUser() != null ? staffAuth.getUser().getId() : null;
            String actorRole = (staffAuth.getUser() != null && staffAuth.getUser().getRole() != null)
                    ? staffAuth.getUser().getRole().name() : null;
            auditLogService.record(actorId, actorRole, "CHECK_IN_BY_QR",
                    "BOOKING", String.valueOf(bookingId),
                    Map.of("status", oldStatus.name()),
                    Map.of("status", BookingStatusEnum.CHECKED_IN.name(), "accommodationId", actualAccId));
        }

        return BookingDetailDTO.builder()
                .bookingId(booking.getBookingId())
                .customerName(booking.getCustomerName())
                .customerPhone(booking.getCustomerPhone())
                .customerEmail(booking.getCustomerEmail())
                .checkInAt(booking.getCheckInAt())
                .checkOutAt(booking.getCheckOutAt())
                .originalPrice(booking.getOriginalPrice())
                .discountedPrice(booking.getDiscountedPrice())
                .finalPrice(booking.getFinalPrice())
                .status(booking.getStatus().name())
                .accommodationName(booking.getRoom().getRoomType().getAccommodation().getAccommodationName())
                .roomType(booking.getRoom().getRoomType().getName())
                .roomNumber(booking.getRoom().getName())
                .lat(booking.getRoom().getRoomType().getAccommodation().getLatitude())
                .lng(booking.getRoom().getRoomType().getAccommodation().getLongitude())
                .reviewId(booking.getReview() != null ? booking.getReview().getReviewId() : null)
                .build();
    }

    private String signHmac(String data) {
        try {
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            SecretKeySpec secretKey = new SecretKeySpec(qrSecret.getBytes(StandardCharsets.UTF_8), HMAC_ALGORITHM);
            mac.init(secretKey);
            byte[] rawHmac = mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(rawHmac);
        } catch (Exception ex) {
            throw new IllegalStateException("Không thể ký HMAC-SHA256 cho mã QR Check-in", ex);
        }
    }
}
