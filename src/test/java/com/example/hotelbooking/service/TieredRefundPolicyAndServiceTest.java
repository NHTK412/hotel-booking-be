package com.example.hotelbooking.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

import com.example.hotelbooking.dto.refund.CancelBookingRequestDTO;
import com.example.hotelbooking.dto.refund.RefundResponseDTO;
import com.example.hotelbooking.enums.AccommodationStaffRoleEnum;
import com.example.hotelbooking.enums.BookingStatusEnum;
import com.example.hotelbooking.enums.PaymentStatusEnum;
import com.example.hotelbooking.enums.RefundStatusEnum;
import com.example.hotelbooking.enums.StatusEnum;
import com.example.hotelbooking.enums.UserRoleEnum;
import com.example.hotelbooking.event.BookingCanceledEvent;
import com.example.hotelbooking.event.RefundCompletedEvent;
import com.example.hotelbooking.event.RefundRequestedEvent;
import com.example.hotelbooking.exception.BadRequestException;
import com.example.hotelbooking.exception.ConflictException;
import com.example.hotelbooking.model.Accommodation;
import com.example.hotelbooking.model.AccommodationStaff;
import com.example.hotelbooking.model.Booking;
import com.example.hotelbooking.model.Payment;
import com.example.hotelbooking.model.Refund;
import com.example.hotelbooking.model.Room;
import com.example.hotelbooking.model.RoomType;
import com.example.hotelbooking.model.User;
import com.example.hotelbooking.model.UserAuthProvider;
import com.example.hotelbooking.policy.TieredRefundPolicy;
import com.example.hotelbooking.repository.BookingRepository;
import com.example.hotelbooking.repository.PaymentRepository;
import com.example.hotelbooking.repository.RefundRepository;
import com.example.hotelbooking.repository.UserAuthProviderRepository;
import com.example.hotelbooking.util.BookingPolicyConstants;

@ExtendWith(MockitoExtension.class)
@DisplayName("Unit Tests for TieredRefundPolicy & RefundService (HBV2-17)")
class TieredRefundPolicyAndServiceTest {

    @Mock
    private BookingRepository bookingRepository;
    @Mock
    private PaymentRepository paymentRepository;
    @Mock
    private RefundRepository refundRepository;
    @Mock
    private UserAuthProviderRepository userAuthProviderRepository;
    @Mock
    private ApplicationEventPublisher eventPublisher;
    @Mock
    private VoucherService voucherService;

    private TieredRefundPolicy tieredRefundPolicy;
    private RefundService refundService;

    private User customer;
    private UserAuthProvider customerProvider;
    private User manager;
    private UserAuthProvider managerProvider;
    private User admin;
    private UserAuthProvider adminProvider;
    private Booking confirmedBooking;
    private Payment successPayment;

    @BeforeEach
    void setUp() {
        tieredRefundPolicy = new TieredRefundPolicy();
        refundService = new RefundService(
                bookingRepository,
                paymentRepository,
                refundRepository,
                userAuthProviderRepository,
                tieredRefundPolicy,
                eventPublisher,
                voucherService);

        customer = new User();
        customer.setId(1L);
        customer.setRole(UserRoleEnum.ROLE_CUSTOMER);
        customerProvider = new UserAuthProvider();
        customerProvider.setProviderUserId("cust@test.com");
        customerProvider.setUser(customer);

        Accommodation acc = new Accommodation();
        acc.setAccommodationId(10L);
        acc.setAccommodationName("Ocean Hotel");
        acc.setIsDeleted(false);

        RoomType rt = new RoomType();
        rt.setRoomtypeId(100L);
        rt.setName("Deluxe");
        rt.setAccommodation(acc);

        Room room = new Room();
        room.setRoomId(500L);
        room.setName("101");
        room.setRoomType(rt);

        manager = new User();
        manager.setId(2L);
        manager.setRole(UserRoleEnum.ROLE_HOST);
        manager.setStatus(StatusEnum.ACTIVE);
        manager.setIsActive(true);
        manager.setIsDeleted(false);
        AccommodationStaff staff = new AccommodationStaff();
        staff.setAccommodation(acc);
        staff.setUser(manager);
        staff.setRole(AccommodationStaffRoleEnum.ROLE_MANAGER);
        staff.setStatus(StatusEnum.ACTIVE);
        staff.setIsDeleted(false);
        manager.setAccommodationStaffs(List.of(staff));
        managerProvider = new UserAuthProvider();
        managerProvider.setProviderUserId("mgr@hotel.com");
        managerProvider.setUser(manager);

        admin = new User();
        admin.setId(99L);
        admin.setRole(UserRoleEnum.ROLE_ADMIN);
        adminProvider = new UserAuthProvider();
        adminProvider.setProviderUserId("admin@hotel.com");
        adminProvider.setUser(admin);

        successPayment = new Payment();
        successPayment.setPaymentId(700L);
        successPayment.setAmount(1500001.0);
        successPayment.setStatus(PaymentStatusEnum.SUCCESS);

        confirmedBooking = new Booking();
        confirmedBooking.setBookingId(1000L);
        confirmedBooking.setUser(customer);
        confirmedBooking.setRoom(room);
        confirmedBooking.setStatus(BookingStatusEnum.CONFIRMED);
        confirmedBooking.setFinalPrice(1500001.0);
        confirmedBooking.setPayments(List.of(successPayment));
        confirmedBooking.setCheckInAt(LocalDateTime.now(BookingPolicyConstants.SYSTEM_ZONE_ID).plusHours(60));
    }

    @Test
    @DisplayName("TieredRefundPolicy: Kiểm chứng chính xác các mốc >=48h (100%), 24h-48h (50% HALF_UP), <24h (0%) & Host Cancel (100%)")
    void tieredRefundPolicy_calculatesExactAmounts() {
        LocalDateTime now = LocalDateTime.now(BookingPolicyConstants.SYSTEM_ZONE_ID);
        BigDecimal paid = new BigDecimal("1500001.00");

        var full = tieredRefundPolicy.calculate(BookingStatusEnum.CONFIRMED, paid, now.plusHours(49), now, false);
        assertEquals(100, full.refundPercent());
        assertEquals(new BigDecimal("1500001.00"), full.refundAmount());

        var half = tieredRefundPolicy.calculate(BookingStatusEnum.CONFIRMED, paid, now.plusHours(30), now, false);
        assertEquals(50, half.refundPercent());
        assertEquals(new BigDecimal("750000.50"), half.refundAmount());

        var none = tieredRefundPolicy.calculate(BookingStatusEnum.CONFIRMED, paid, now.plusHours(10), now, false);
        assertEquals(0, none.refundPercent());
        assertEquals(new BigDecimal("0.00"), none.refundAmount());

        var host = tieredRefundPolicy.calculate(BookingStatusEnum.CONFIRMED, paid, now.plusHours(2), now, true);
        assertEquals(100, host.refundPercent());
        assertEquals(new BigDecimal("1500001.00"), host.refundAmount());
    }

    @Test
    @DisplayName("Hủy đơn CONFIRMED >= 48h: Tạo Refund 100%, chuyển Payment -> REFUND_PENDING và phát Event")
    void cancelConfirmedBooking_over48Hours_createsFullRefundAndPublishesEvents() {
        when(userAuthProviderRepository.findByProviderUserId("cust@test.com")).thenReturn(Optional.of(customerProvider));
        when(bookingRepository.findById(1000L)).thenReturn(Optional.of(confirmedBooking));
        when(refundRepository.save(any(Refund.class))).thenAnswer(inv -> {
            Refund r = inv.getArgument(0);
            r.setRefundId(88L);
            return r;
        });

        var res = refundService.cancelBookingByCustomer("cust@test.com", 1000L, null);

        assertEquals(BookingStatusEnum.CANCELED.name(), res.getStatus());
        assertEquals(PaymentStatusEnum.REFUND_PENDING, successPayment.getStatus());
        verify(refundRepository).save(any(Refund.class));
        verify(eventPublisher).publishEvent(any(RefundRequestedEvent.class));
        verify(eventPublisher).publishEvent(any(BookingCanceledEvent.class));
    }

    @Test
    @DisplayName("Hủy đơn CONFIRMED < 24h: Nếu confirmZeroRefund=false bị chặn 400 CONFIRMATION_REQUIRED; nếu true thì hủy 0% không tạo Refund")
    void cancelConfirmedBooking_under24Hours_requiresConfirmation() {
        confirmedBooking.setCheckInAt(LocalDateTime.now(BookingPolicyConstants.SYSTEM_ZONE_ID).plusHours(5));
        when(userAuthProviderRepository.findByProviderUserId("cust@test.com")).thenReturn(Optional.of(customerProvider));
        when(bookingRepository.findById(1000L)).thenReturn(Optional.of(confirmedBooking));

        BadRequestException ex = assertThrows(BadRequestException.class,
                () -> refundService.cancelBookingByCustomer("cust@test.com", 1000L,
                        CancelBookingRequestDTO.builder().confirmZeroRefund(false).build()));
        assertEquals("CONFIRMATION_REQUIRED", ex.getErrorCode());

        var res = refundService.cancelBookingByCustomer("cust@test.com", 1000L,
                CancelBookingRequestDTO.builder().confirmZeroRefund(true).build());
        assertEquals(BookingStatusEnum.CANCELED.name(), res.getStatus());
        verify(refundRepository, never()).save(any());
    }

    @Test
    @DisplayName("Cấm hủy đơn đã CHECKED_IN (trả 409 INVALID_STATE_TRANSITION)")
    void cancelCheckedInBooking_throwsConflict() {
        confirmedBooking.setStatus(BookingStatusEnum.CHECKED_IN);
        when(userAuthProviderRepository.findByProviderUserId("cust@test.com")).thenReturn(Optional.of(customerProvider));
        when(bookingRepository.findById(1000L)).thenReturn(Optional.of(confirmedBooking));

        ConflictException ex = assertThrows(ConflictException.class,
                () -> refundService.cancelBookingByCustomer("cust@test.com", 1000L, null));
        assertEquals("INVALID_STATE_TRANSITION", ex.getErrorCode());
    }

    @Test
    @DisplayName("Host hủy đơn bắt buộc nhập lý do và luôn hoàn 100%, Admin phê duyệt hoàn tất Refund")
    void hostCancelAndAdminApproveRefund_workEndToEnd() {
        confirmedBooking.setCheckInAt(LocalDateTime.now(BookingPolicyConstants.SYSTEM_ZONE_ID).plusHours(2));
        when(userAuthProviderRepository.findByProviderUserId("mgr@hotel.com")).thenReturn(Optional.of(managerProvider));
        when(bookingRepository.findById(1000L)).thenReturn(Optional.of(confirmedBooking));
        when(refundRepository.save(any(Refund.class))).thenAnswer(inv -> {
            Refund r = inv.getArgument(0);
            r.setRefundId(90L);
            return r;
        });

        assertThrows(BadRequestException.class,
                () -> refundService.cancelBookingByHost("mgr@hotel.com", 1000L, " "));

        var canceled = refundService.cancelBookingByHost("mgr@hotel.com", 1000L, "Sự cố bảo trì phòng");
        assertEquals(BookingStatusEnum.CANCELED.name(), canceled.getStatus());

        Refund pendingRefund = Refund.builder()
                .refundId(90L)
                .booking(confirmedBooking)
                .payment(successPayment)
                .amount(new BigDecimal("1500001.00"))
                .refundPercent(100)
                .status(RefundStatusEnum.PENDING)
                .build();
        when(userAuthProviderRepository.findByProviderUserId("admin@hotel.com")).thenReturn(Optional.of(adminProvider));
        when(refundRepository.findById(90L)).thenReturn(Optional.of(pendingRefund));

        RefundResponseDTO approved = refundService.approveRefund("admin@hotel.com", 90L);
        assertEquals(RefundStatusEnum.COMPLETED, approved.getStatus());
        assertEquals(PaymentStatusEnum.REFUNDED, successPayment.getStatus());
        verify(eventPublisher).publishEvent(any(RefundCompletedEvent.class));
    }
}
