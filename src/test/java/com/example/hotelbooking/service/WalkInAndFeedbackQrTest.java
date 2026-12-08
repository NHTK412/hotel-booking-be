package com.example.hotelbooking.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.example.hotelbooking.config.VnPayProperties;
import com.example.hotelbooking.dto.booking.WalkInBookingRequestDTO;
import com.example.hotelbooking.dto.booking.WalkInBookingResponseDTO;
import com.example.hotelbooking.dto.feedback.GuestFeedbackDTO;
import com.example.hotelbooking.dto.feedback.SubmitWalkInFeedbackDTO;
import com.example.hotelbooking.enums.BookingSourceEnum;
import com.example.hotelbooking.enums.BookingStatusEnum;
import com.example.hotelbooking.enums.StatusEnum;
import com.example.hotelbooking.enums.UserRoleEnum;
import com.example.hotelbooking.exception.AccessDeniedException;
import com.example.hotelbooking.exception.BadRequestException;
import com.example.hotelbooking.exception.ConflictException;
import com.example.hotelbooking.model.Accommodation;
import com.example.hotelbooking.model.Booking;
import com.example.hotelbooking.model.FeedbackQrToken;
import com.example.hotelbooking.model.GuestFeedback;
import com.example.hotelbooking.model.Payment;
import com.example.hotelbooking.model.Room;
import com.example.hotelbooking.model.RoomType;
import com.example.hotelbooking.model.User;
import com.example.hotelbooking.model.UserAuthProvider;
import com.example.hotelbooking.payment.PaymentGatewayFactory;
import com.example.hotelbooking.payment.VnPayGatewayAdapter;
import com.example.hotelbooking.repository.AccommodationRepository;
import com.example.hotelbooking.repository.BookingRepository;
import com.example.hotelbooking.repository.FeedbackQrTokenRepository;
import com.example.hotelbooking.repository.GuestFeedbackRepository;
import com.example.hotelbooking.repository.PaymentRepository;
import com.example.hotelbooking.repository.RoomRepository;
import com.example.hotelbooking.repository.RoomTypeRepository;
import com.example.hotelbooking.repository.UserAuthProviderRepository;
import com.example.hotelbooking.security.CustomUserDetails;
import com.example.hotelbooking.util.BookingPolicyConstants;

@DisplayName("Unit Tests for Walk-in Booking (CASH & VNPAY QR) and Private Feedback QR Anti-Fraud (HBV2-55 & HBV2-59)")
class WalkInAndFeedbackQrTest {

    private RoomTypeRepository roomTypeRepository;
    private RoomRepository roomRepository;
    private BookingRepository bookingRepository;
    private PaymentRepository paymentRepository;
    private UserAuthProviderRepository userAuthProviderRepository;
    private FeedbackQrTokenRepository feedbackQrTokenRepository;
    private GuestFeedbackRepository guestFeedbackRepository;
    private AccommodationRepository accommodationRepository;

    private WalkInBookingService walkInBookingService;
    private FeedbackQrService feedbackQrService;

    @BeforeEach
    void setUp() {
        roomTypeRepository = mock(RoomTypeRepository.class);
        roomRepository = mock(RoomRepository.class);
        bookingRepository = mock(BookingRepository.class);
        paymentRepository = mock(PaymentRepository.class);
        userAuthProviderRepository = mock(UserAuthProviderRepository.class);
        feedbackQrTokenRepository = mock(FeedbackQrTokenRepository.class);
        guestFeedbackRepository = mock(GuestFeedbackRepository.class);
        accommodationRepository = mock(AccommodationRepository.class);

        VnPayProperties vnPayProps = new VnPayProperties();
        vnPayProps.setTmnCode("TESTTMN");
        vnPayProps.setHashSecret("test-secret-walkin");
        VnPayGatewayAdapter vnPayAdapter = new VnPayGatewayAdapter(vnPayProps);

        walkInBookingService = new WalkInBookingService(
                roomTypeRepository,
                roomRepository,
                bookingRepository,
                paymentRepository,
                userAuthProviderRepository,
                new PaymentGatewayFactory(List.of(vnPayAdapter)));

        feedbackQrService = new FeedbackQrService(
                bookingRepository,
                feedbackQrTokenRepository,
                guestFeedbackRepository,
                userAuthProviderRepository,
                accommodationRepository,
                "test-feedback-qr-secret-2026",
                120L);
    }

    private UserAuthProvider adminAuth(Long userId, String providerId) {
        User admin = new User();
        admin.setId(userId);
        admin.setEmail("admin@hotel.local");
        admin.setRole(UserRoleEnum.ROLE_ADMIN);
        UserAuthProvider auth = new UserAuthProvider();
        auth.setUser(admin);
        auth.setProviderUserId(providerId);
        return auth;
    }

    private Room sampleRoom(Long accId, Long rtId, Long roomId) {
        Accommodation acc = new Accommodation();
        acc.setAccommodationId(accId);
        acc.setAccommodationName("Homestay Đà Lạt");
        acc.setIsDeleted(false);

        RoomType rt = new RoomType();
        rt.setRoomtypeId(rtId);
        rt.setName("Phòng Đôi View Đồi");
        rt.setPrice(800_000.0);
        rt.setStatus(StatusEnum.ACTIVE);
        rt.setIsDeleted(false);
        rt.setAccommodation(acc);

        Room room = new Room();
        room.setRoomId(roomId);
        room.setName("P202");
        room.setRoomType(rt);
        return room;
    }

    @Test
    @DisplayName("Walk-in CASH check-in ngay lập tức: tạo đơn CHECKED_IN + Payment CASH (không trả URL VNPay)")
    void createWalkInBooking_cashCheckInNow_succeeds() {
        UserAuthProvider staff = adminAuth(1L, "staff-1");
        Room room = sampleRoom(10L, 20L, 30L);

        when(userAuthProviderRepository.findByProviderUserId("staff-1")).thenReturn(Optional.of(staff));
        when(roomTypeRepository.findById(20L)).thenReturn(Optional.of(room.getRoomType()));
        when(roomRepository.findFirstAvailableRoomForUpdateSkipLocked(any(), any(), any()))
                .thenReturn(Optional.of(room));
        when(bookingRepository.existsOverlappingBooking(any(), any(), any())).thenReturn(false);
        when(bookingRepository.save(any(Booking.class))).thenAnswer(inv -> {
            Booking b = inv.getArgument(0);
            b.setBookingId(701L);
            return b;
        });

        WalkInBookingRequestDTO req = new WalkInBookingRequestDTO();
        req.setRoomTypeId(20L);
        req.setCustomerName("Trần Khách Lẻ");
        req.setCustomerPhone("0901234567");
        req.setCheckInDate(LocalDate.now(BookingPolicyConstants.SYSTEM_ZONE_ID));
        req.setCheckOutDate(LocalDate.now(BookingPolicyConstants.SYSTEM_ZONE_ID).plusDays(2));
        req.setPaymentMethod("CASH");
        req.setCheckInImmediately(true);

        WalkInBookingResponseDTO res = walkInBookingService.createWalkInBooking("staff-1", req, "127.0.0.1");

        assertEquals("CHECKED_IN", res.getBooking().getStatus());
        assertEquals("WALK_IN", res.getBooking().getBookingSource());
        assertEquals("CASH", res.getPaymentProvider());
        assertEquals("SUCCESS", res.getPaymentStatus());
        assertEquals(1_600_000.0, res.getBooking().getFinalPrice());
        assertNull(res.getPaymentUrl());
        verify(paymentRepository, times(1)).save(any(Payment.class));
    }

    @Test
    @DisplayName("Walk-in VNPAY QR: tạo đơn WAITING_FOR_PAYMENT và trả về URL VNPay 2.1.0 để vẽ QR")
    void createWalkInBooking_vnpayQr_returnsPaymentUrl() {
        UserAuthProvider staff = adminAuth(1L, "staff-1");
        Room room = sampleRoom(10L, 20L, 30L);

        when(userAuthProviderRepository.findByProviderUserId("staff-1")).thenReturn(Optional.of(staff));
        when(roomTypeRepository.findById(20L)).thenReturn(Optional.of(room.getRoomType()));
        when(roomRepository.findFirstAvailableRoomForUpdateSkipLocked(any(), any(), any()))
                .thenReturn(Optional.of(room));
        when(bookingRepository.existsOverlappingBooking(any(), any(), any())).thenReturn(false);
        when(bookingRepository.save(any(Booking.class))).thenAnswer(inv -> {
            Booking b = inv.getArgument(0);
            b.setBookingId(702L);
            return b;
        });

        WalkInBookingRequestDTO req = new WalkInBookingRequestDTO();
        req.setRoomTypeId(20L);
        req.setCustomerName("Lê Quét Mã");
        req.setCustomerPhone("0909998887");
        req.setCheckInDate(LocalDate.now(BookingPolicyConstants.SYSTEM_ZONE_ID));
        req.setCheckOutDate(LocalDate.now(BookingPolicyConstants.SYSTEM_ZONE_ID).plusDays(1));
        req.setPaymentMethod("VNPAY");

        WalkInBookingResponseDTO res = walkInBookingService.createWalkInBooking("staff-1", req, "127.0.0.1");

        assertEquals("WAITING_FOR_PAYMENT", res.getBooking().getStatus());
        assertEquals("VNPAY", res.getPaymentProvider());
        assertEquals("PENDING", res.getPaymentStatus());
        assertNotNull(res.getPaymentUrl());
        assertTrue(res.getPaymentUrl().contains("vnp_SecureHash="));
    }

    @Test
    @DisplayName("Minimum Stay Guard: đơn Walk-in checkout sớm dưới 2 giờ bị từ chối cấp mã QR phản hồi")
    void generateFeedbackQr_underMinimumStay_throwsBadRequest() {
        UserAuthProvider staff = adminAuth(1L, "staff-1");
        Room room = sampleRoom(10L, 20L, 30L);
        LocalDateTime now = LocalDateTime.now(BookingPolicyConstants.SYSTEM_ZONE_ID);

        Booking shortStay = new Booking();
        shortStay.setBookingId(801L);
        shortStay.setRoom(room);
        shortStay.setBookingSource(BookingSourceEnum.WALK_IN);
        shortStay.setStatus(BookingStatusEnum.CHECKED_OUT);
        shortStay.setActualCheckInAt(now.minusMinutes(30));
        shortStay.setActualCheckOutAt(now);

        when(userAuthProviderRepository.findByProviderUserId("staff-1")).thenReturn(Optional.of(staff));
        when(bookingRepository.findById(801L)).thenReturn(Optional.of(shortStay));
        when(guestFeedbackRepository.existsByBooking_BookingId(801L)).thenReturn(false);

        BadRequestException ex = assertThrows(BadRequestException.class,
                () -> feedbackQrService.generateFeedbackQrForBooking("staff-1", 801L));
        assertEquals("MINIMUM_STAY_NOT_MET", ex.getErrorCode());
    }

    @Test
    @DisplayName("Phản hồi QR nội bộ: cấp QR hợp lệ -> khách gửi thành công -> quét lại lần 2 trả 409; Staff tự gửi trả 403")
    void feedbackQrLifecycle_singleUseAndBlockStaff() {
        UserAuthProvider staff = adminAuth(1L, "staff-1");
        Room room = sampleRoom(10L, 20L, 30L);
        LocalDateTime now = LocalDateTime.now(BookingPolicyConstants.SYSTEM_ZONE_ID);

        Booking validWalkIn = new Booking();
        validWalkIn.setBookingId(802L);
        validWalkIn.setRoom(room);
        validWalkIn.setCustomerName("Khách Vãng Lai");
        validWalkIn.setBookingSource(BookingSourceEnum.WALK_IN);
        validWalkIn.setStatus(BookingStatusEnum.CHECKED_OUT);
        validWalkIn.setActualCheckInAt(now.minusHours(5));
        validWalkIn.setActualCheckOutAt(now);

        when(userAuthProviderRepository.findByProviderUserId("staff-1")).thenReturn(Optional.of(staff));
        when(bookingRepository.findById(802L)).thenReturn(Optional.of(validWalkIn));
        when(guestFeedbackRepository.existsByBooking_BookingId(802L)).thenReturn(false);
        when(feedbackQrTokenRepository.findByBooking_BookingId(802L)).thenReturn(Optional.empty());
        when(feedbackQrTokenRepository.save(any(FeedbackQrToken.class))).thenAnswer(inv -> inv.getArgument(0));
        when(accommodationRepository.findById(10L)).thenReturn(Optional.of(room.getRoomType().getAccommodation()));

        Map<String, Object> qrData = feedbackQrService.generateFeedbackQrForBooking("staff-1", 802L);
        String signedToken = (String) qrData.get("token");
        String jti = (String) qrData.get("jti");
        assertNotNull(signedToken);

        // 1. Chặn Staff/Admin tự gửi phản hồi -> 403 Forbidden
        CustomUserDetails staffPrincipal = mock(CustomUserDetails.class);
        when(staffPrincipal.getProviderId()).thenReturn("staff-1");

        SubmitWalkInFeedbackDTO req = new SubmitWalkInFeedbackDTO();
        req.setToken(signedToken);
        req.setRating(5);
        req.setComment("Tự chấm 5 sao");
        assertThrows(AccessDeniedException.class,
                () -> feedbackQrService.submitWalkInFeedback(req, staffPrincipal, "127.0.0.1"));

        // 2. Khách vãng lai (anonymous) gửi thành công
        FeedbackQrToken savedTokenEntity = FeedbackQrToken.builder()
                .jti(jti)
                .booking(validWalkIn)
                .accommodationId(10L)
                .expiresAt(now.plusHours(48))
                .build();
        when(feedbackQrTokenRepository.findByJtiForUpdate(jti)).thenReturn(Optional.of(savedTokenEntity));
        when(guestFeedbackRepository.save(any(GuestFeedback.class))).thenAnswer(inv -> {
            GuestFeedback gf = inv.getArgument(0);
            gf.setFeedbackId(901L);
            return gf;
        });

        GuestFeedbackDTO submitted = feedbackQrService.submitWalkInFeedback(req, null, "1.2.3.4");
        assertEquals(901L, submitted.getFeedbackId());
        assertEquals(5, submitted.getRating());
        assertNotNull(savedTokenEntity.getUsedAt());

        // 3. Quét lại lần 2 -> 409 Conflict (single-use)
        assertThrows(ConflictException.class,
                () -> feedbackQrService.submitWalkInFeedback(req, null, "1.2.3.4"));
    }
}
