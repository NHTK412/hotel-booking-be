package com.example.hotelbooking.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import com.example.hotelbooking.controller.PaymentStatusController;
import com.example.hotelbooking.dto.booking.BookingDetailDTO;
import com.example.hotelbooking.enums.AccommodationStaffRoleEnum;
import com.example.hotelbooking.enums.ApprovalStatusEnum;
import com.example.hotelbooking.enums.BookingStatusEnum;
import com.example.hotelbooking.enums.PaymentStatusEnum;
import com.example.hotelbooking.enums.StatusEnum;
import com.example.hotelbooking.enums.UserRoleEnum;
import com.example.hotelbooking.exception.AccessDeniedException;
import com.example.hotelbooking.exception.BadRequestException;
import com.example.hotelbooking.model.Accommodation;
import com.example.hotelbooking.model.AccommodationStaff;
import com.example.hotelbooking.model.Booking;
import com.example.hotelbooking.model.Payment;
import com.example.hotelbooking.model.Review;
import com.example.hotelbooking.model.Room;
import com.example.hotelbooking.model.RoomType;
import com.example.hotelbooking.model.User;
import com.example.hotelbooking.model.UserAuthProvider;
import com.example.hotelbooking.repository.AccommodationRepository;
import com.example.hotelbooking.repository.AccommodationStaffRepository;
import com.example.hotelbooking.repository.BookingRepository;
import com.example.hotelbooking.repository.ReviewRepository;
import com.example.hotelbooking.repository.UserAuthProviderRepository;
import com.example.hotelbooking.repository.UserRepository;
import com.example.hotelbooking.security.CustomUserDetails;

@ExtendWith(MockitoExtension.class)
@DisplayName("Unit & Flow Tests for Admin Approval, Payment Polling & Signed Check-in QR (HBV2-24)")
class AdminApprovalPollingAndQrTest {

    @Mock
    private BookingRepository bookingRepository;
    @Mock
    private UserAuthProviderRepository userAuthProviderRepository;
    @Mock
    private AccommodationRepository accommodationRepository;
    @Mock
    private AccommodationStaffRepository accommodationStaffRepository;
    @Mock
    private UserRepository userRepository;
    @Mock
    private ReviewRepository reviewRepository;
    @Mock
    private AuditLogService auditLogService;

    private CheckInQrService checkInQrService;
    private AdminOperationsService adminOperationsService;
    private PaymentStatusController paymentStatusController;

    private Accommodation hotelA;
    private Accommodation hotelB;
    private Booking confirmedBooking;
    private UserAuthProvider receptionistHotelA;
    private UserAuthProvider receptionistHotelB;
    private UserAuthProvider customerOwner;
    private UserAuthProvider customerIntruder;
    private UserAuthProvider adminAuth;

    @BeforeEach
    void setUp() {
        checkInQrService = new CheckInQrService(
                bookingRepository, userAuthProviderRepository, "test-hmac-qr-secret-key-2026");
        ReflectionTestUtils.setField(checkInQrService, "auditLogService", auditLogService);

        adminOperationsService = new AdminOperationsService(
                accommodationRepository, accommodationStaffRepository, userRepository,
                userAuthProviderRepository, reviewRepository, bookingRepository);
        ReflectionTestUtils.setField(adminOperationsService, "auditLogService", auditLogService);

        paymentStatusController = new PaymentStatusController(
                bookingRepository, userAuthProviderRepository, checkInQrService);

        hotelA = new Accommodation();
        hotelA.setAccommodationId(10L);
        hotelA.setAccommodationName("Hotel A");
        hotelA.setApprovalStatus(ApprovalStatusEnum.PENDING);
        hotelA.setIsDeleted(false);

        hotelB = new Accommodation();
        hotelB.setAccommodationId(20L);
        hotelB.setAccommodationName("Hotel B");
        hotelB.setIsDeleted(false);

        RoomType rt = new RoomType();
        rt.setRoomtypeId(100L);
        rt.setName("Deluxe");
        rt.setAccommodation(hotelA);

        Room room = new Room();
        room.setRoomId(1000L);
        room.setName("101");
        room.setRoomType(rt);

        User owner = new User();
        owner.setId(5L);
        owner.setRole(UserRoleEnum.ROLE_CUSTOMER);
        customerOwner = new UserAuthProvider();
        customerOwner.setProviderUserId("owner@test.com");
        customerOwner.setUser(owner);

        User intruder = new User();
        intruder.setId(6L);
        intruder.setRole(UserRoleEnum.ROLE_CUSTOMER);
        customerIntruder = new UserAuthProvider();
        customerIntruder.setProviderUserId("intruder@test.com");
        customerIntruder.setUser(intruder);

        User recA = new User();
        recA.setId(7L);
        recA.setRole(UserRoleEnum.ROLE_HOST);
        AccommodationStaff staffA = new AccommodationStaff();
        staffA.setAccommodation(hotelA);
        staffA.setUser(recA);
        staffA.setRole(AccommodationStaffRoleEnum.ROLE_RECEPTIONIST);
        staffA.setStatus(StatusEnum.ACTIVE);
        recA.setAccommodationStaffs(List.of(staffA));
        receptionistHotelA = new UserAuthProvider();
        receptionistHotelA.setProviderUserId("recA@hotel.com");
        receptionistHotelA.setUser(recA);

        User recB = new User();
        recB.setId(8L);
        recB.setRole(UserRoleEnum.ROLE_HOST);
        AccommodationStaff staffB = new AccommodationStaff();
        staffB.setAccommodation(hotelB);
        staffB.setUser(recB);
        staffB.setRole(AccommodationStaffRoleEnum.ROLE_RECEPTIONIST);
        staffB.setStatus(StatusEnum.ACTIVE);
        recB.setAccommodationStaffs(List.of(staffB));
        receptionistHotelB = new UserAuthProvider();
        receptionistHotelB.setProviderUserId("recB@hotel.com");
        receptionistHotelB.setUser(recB);

        User admin = new User();
        admin.setId(1L);
        admin.setRole(UserRoleEnum.ROLE_ADMIN);
        adminAuth = new UserAuthProvider();
        adminAuth.setProviderUserId("admin@hotel.com");
        adminAuth.setUser(admin);

        confirmedBooking = new Booking();
        confirmedBooking.setBookingId(700L);
        confirmedBooking.setUser(owner);
        confirmedBooking.setRoom(room);
        confirmedBooking.setStatus(BookingStatusEnum.CONFIRMED);
        confirmedBooking.setFinalPrice(1500000.0);

        Payment p = new Payment();
        p.setPaymentId(900L);
        p.setStatus(PaymentStatusEnum.SUCCESS);
        p.setProviderTransId("261206_700");
        confirmedBooking.setPayments(List.of(p));
    }

    @Test
    @DisplayName("Signed QR HMAC: từ chối token giả mạo (400), hết hạn (400), sai cơ sở (403); token hợp lệ chuyển sang CHECKED_IN")
    void signedQrSecurityAndCheckInFlow() {
        String validToken = checkInQrService.generateTokenForBooking(confirmedBooking);
        assertNotNull(validToken);

        // 1. Giả mạo chữ ký
        BadRequestException forgedEx = assertThrows(BadRequestException.class,
                () -> checkInQrService.checkInByQr("recA@hotel.com", validToken + "tampered"));
        assertEquals("QR_TOKEN_INVALID", forgedEx.getErrorCode());

        // 2. Token hết hạn
        String expiredToken = checkInQrService.generateTokenForBooking(confirmedBooking, Instant.now().minusSeconds(60));
        BadRequestException expiredEx = assertThrows(BadRequestException.class,
                () -> checkInQrService.checkInByQr("recA@hotel.com", expiredToken));
        assertEquals("QR_TOKEN_EXPIRED", expiredEx.getErrorCode());

        // 3. Lễ tân của khách sạn B quét mã của khách sạn A -> 403 AccessDenied
        when(userAuthProviderRepository.findByProviderUserId("recB@hotel.com")).thenReturn(Optional.of(receptionistHotelB));
        when(bookingRepository.findById(700L)).thenReturn(Optional.of(confirmedBooking));
        assertThrows(AccessDeniedException.class,
                () -> checkInQrService.checkInByQr("recB@hotel.com", validToken));

        // 4. Lễ tân đúng khách sạn A quét -> CHECKED_IN + AuditLog
        when(userAuthProviderRepository.findByProviderUserId("recA@hotel.com")).thenReturn(Optional.of(receptionistHotelA));
        BookingDetailDTO res = checkInQrService.checkInByQr("recA@hotel.com", validToken);
        assertEquals("CHECKED_IN", res.getStatus());
        verify(auditLogService).record(any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("Payment Status Polling: chống IDOR (403) và trả về trạng thái paid=true kèm checkInQrToken cho chủ đơn")
    void paymentStatusPollingAndAntiIdor() {
        when(bookingRepository.findById(700L)).thenReturn(Optional.of(confirmedBooking));

        CustomUserDetails intruderDetails = new CustomUserDetails(
                6L, "intruder@test.com", UserRoleEnum.ROLE_CUSTOMER, "Intruder", "", List.of());
        when(userAuthProviderRepository.findByProviderUserId("intruder@test.com")).thenReturn(Optional.of(customerIntruder));
        assertThrows(AccessDeniedException.class,
                () -> paymentStatusController.getPaymentStatus(intruderDetails, 700L));

        CustomUserDetails ownerDetails = new CustomUserDetails(
                5L, "owner@test.com", UserRoleEnum.ROLE_CUSTOMER, "Owner", "", List.of());
        when(userAuthProviderRepository.findByProviderUserId("owner@test.com")).thenReturn(Optional.of(customerOwner));
        var response = paymentStatusController.getPaymentStatus(ownerDetails, 700L);
        Map<String, Object> data = response.getBody().getData();
        assertEquals(true, data.get("paid"));
        assertEquals(BookingStatusEnum.CONFIRMED, data.get("bookingStatus"));
        assertNotNull(data.get("checkInQrToken"));
    }

    @Test
    @DisplayName("Admin phê duyệt cơ sở lưu trú, ẩn review vi phạm kèm AuditLog và thống kê toàn sàn")
    void adminApprovalModerationAndAnalytics() {
        when(userAuthProviderRepository.findByProviderUserId("admin@hotel.com")).thenReturn(Optional.of(adminAuth));
        when(accommodationRepository.findById(10L)).thenReturn(Optional.of(hotelA));

        Map<String, Object> approved = adminOperationsService.updateAccommodationApproval(
                "admin@hotel.com", 10L, ApprovalStatusEnum.APPROVED, "Đạt tiêu chuẩn vận hành");
        assertEquals(ApprovalStatusEnum.APPROVED, approved.get("approvalStatus"));

        Review review = new Review();
        review.setReviewId(55L);
        review.setIsHidden(false);
        when(reviewRepository.findById(55L)).thenReturn(Optional.of(review));

        Map<String, Object> moderated = adminOperationsService.moderateReview(
                "admin@hotel.com", 55L, true, "Ngôn từ xúc phạm");
        assertTrue((Boolean) moderated.get("isHidden"));

        when(userRepository.count()).thenReturn(25L);
        when(accommodationRepository.findAll()).thenReturn(List.of(hotelA, hotelB));
        when(bookingRepository.findAll()).thenReturn(List.of(confirmedBooking));
        Map<String, Object> analytics = adminOperationsService.getPlatformAnalytics();
        assertEquals(25L, analytics.get("totalUsers"));
        assertEquals(1L, analytics.get("confirmedBookings"));
    }
}
