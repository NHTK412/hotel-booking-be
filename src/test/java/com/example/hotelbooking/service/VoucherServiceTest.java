package com.example.hotelbooking.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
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
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

import com.example.hotelbooking.dto.voucher.VoucherRequestDTO;
import com.example.hotelbooking.dto.voucher.VoucherResponseDTO;
import com.example.hotelbooking.dto.voucher.VoucherValidateRequestDTO;
import com.example.hotelbooking.dto.voucher.VoucherValidateResponseDTO;
import com.example.hotelbooking.enums.AccommodationStaffRoleEnum;
import com.example.hotelbooking.enums.StatusEnum;
import com.example.hotelbooking.enums.UserRoleEnum;
import com.example.hotelbooking.enums.VoucherDiscountTypeEnum;
import com.example.hotelbooking.enums.VoucherScopeEnum;
import com.example.hotelbooking.enums.VoucherUsageStatusEnum;
import com.example.hotelbooking.event.VoucherRedeemedEvent;
import com.example.hotelbooking.event.VoucherReleasedEvent;
import com.example.hotelbooking.exception.AccessDeniedException;
import com.example.hotelbooking.exception.BadRequestException;
import com.example.hotelbooking.exception.ConflictException;
import com.example.hotelbooking.model.Accommodation;
import com.example.hotelbooking.model.AccommodationStaff;
import com.example.hotelbooking.model.Booking;
import com.example.hotelbooking.model.User;
import com.example.hotelbooking.model.UserAuthProvider;
import com.example.hotelbooking.model.Voucher;
import com.example.hotelbooking.model.VoucherUsage;
import com.example.hotelbooking.repository.AccommodationRepository;
import com.example.hotelbooking.repository.UserAuthProviderRepository;
import com.example.hotelbooking.repository.VoucherRepository;
import com.example.hotelbooking.repository.VoucherUsageRepository;
import com.example.hotelbooking.util.BookingPolicyConstants;

@ExtendWith(MockitoExtension.class)
@DisplayName("Unit Tests for VoucherService (HBV2-20)")
class VoucherServiceTest {

    @Mock
    private VoucherRepository voucherRepository;
    @Mock
    private VoucherUsageRepository voucherUsageRepository;
    @Mock
    private AccommodationRepository accommodationRepository;
    @Mock
    private UserAuthProviderRepository userAuthProviderRepository;
    @Mock
    private ApplicationEventPublisher eventPublisher;

    @InjectMocks
    private VoucherService voucherService;

    private UserAuthProvider adminAuth;
    private UserAuthProvider managerAuth;
    private UserAuthProvider customerAuth;
    private Accommodation hotel;
    private LocalDateTime now;

    @BeforeEach
    void setUp() {
        now = LocalDateTime.now(BookingPolicyConstants.SYSTEM_ZONE_ID);

        hotel = new Accommodation();
        hotel.setAccommodationId(10L);
        hotel.setAccommodationName("Grand Hotel");
        hotel.setIsDeleted(false);

        User admin = new User();
        admin.setId(1L);
        admin.setRole(UserRoleEnum.ROLE_ADMIN);
        adminAuth = new UserAuthProvider();
        adminAuth.setProviderUserId("admin@hotel.com");
        adminAuth.setUser(admin);

        User manager = new User();
        manager.setId(2L);
        manager.setRole(UserRoleEnum.ROLE_HOST);
        AccommodationStaff staff = new AccommodationStaff();
        staff.setAccommodation(hotel);
        staff.setUser(manager);
        staff.setRole(AccommodationStaffRoleEnum.ROLE_MANAGER);
        staff.setStatus(StatusEnum.ACTIVE);
        manager.setAccommodationStaffs(List.of(staff));
        managerAuth = new UserAuthProvider();
        managerAuth.setProviderUserId("manager@hotel.com");
        managerAuth.setUser(manager);

        User customer = new User();
        customer.setId(3L);
        customer.setRole(UserRoleEnum.ROLE_CUSTOMER);
        customerAuth = new UserAuthProvider();
        customerAuth.setProviderUserId("cust@hotel.com");
        customerAuth.setUser(customer);
    }

    @Test
    @DisplayName("Admin tạo voucher PLATFORM thành công, Manager bị chặn tạo PLATFORM (403)")
    void createPlatformVoucherRbac() {
        VoucherRequestDTO req = VoucherRequestDTO.builder()
                .code("sale2026")
                .scope(VoucherScopeEnum.PLATFORM)
                .discountType(VoucherDiscountTypeEnum.PERCENTAGE)
                .discountValue(new BigDecimal("15"))
                .maxDiscountAmount(new BigDecimal("200000"))
                .minOrderValue(new BigDecimal("500000"))
                .totalQuota(100)
                .maxUsagePerUser(1)
                .startAt(now.minusHours(1))
                .endAt(now.plusDays(10))
                .build();

        when(userAuthProviderRepository.findByProviderUserId("admin@hotel.com")).thenReturn(Optional.of(adminAuth));
        when(voucherRepository.existsByCodeIgnoreCase("SALE2026")).thenReturn(false);
        when(voucherRepository.save(any(Voucher.class))).thenAnswer(inv -> {
            Voucher v = inv.getArgument(0);
            v.setVoucherId(100L);
            return v;
        });

        VoucherResponseDTO created = voucherService.createVoucher("admin@hotel.com", req);
        assertEquals("SALE2026", created.getCode());
        assertEquals(100, created.getRemainingQuota());

        when(userAuthProviderRepository.findByProviderUserId("manager@hotel.com")).thenReturn(Optional.of(managerAuth));
        assertThrows(AccessDeniedException.class, () -> voucherService.createVoucher("manager@hotel.com", req));
    }

    @Test
    @DisplayName("Chặn xóa voucher đã có lượt sử dụng (409 VOUCHER_IN_USE)")
    void blockDeleteVoucherWithUsage() {
        Voucher usedVoucher = Voucher.builder()
                .voucherId(55L)
                .code("USED10")
                .scope(VoucherScopeEnum.PLATFORM)
                .usedCount(2)
                .totalQuota(10)
                .isDeleted(false)
                .status(StatusEnum.ACTIVE)
                .build();

        when(userAuthProviderRepository.findByProviderUserId("admin@hotel.com")).thenReturn(Optional.of(adminAuth));
        when(voucherRepository.findById(55L)).thenReturn(Optional.of(usedVoucher));

        ConflictException ex = assertThrows(ConflictException.class,
                () -> voucherService.deleteVoucher("admin@hotel.com", 55L));
        assertEquals("VOUCHER_IN_USE", ex.getErrorCode());
    }

    @Test
    @DisplayName("Tính giảm giá theo phần trăm có trần maxDiscountAmount và validate thành công")
    void validatePercentageVoucherWithCap() {
        Voucher voucher = Voucher.builder()
                .voucherId(20L)
                .code("VIP20")
                .scope(VoucherScopeEnum.ACCOMMODATION)
                .accommodation(hotel)
                .discountType(VoucherDiscountTypeEnum.PERCENTAGE)
                .discountValue(new BigDecimal("20.00"))
                .maxDiscountAmount(new BigDecimal("150000.00"))
                .minOrderValue(new BigDecimal("500000.00"))
                .totalQuota(5)
                .usedCount(1)
                .maxUsagePerUser(1)
                .startAt(now.minusHours(1))
                .endAt(now.plusDays(5))
                .status(StatusEnum.ACTIVE)
                .isDeleted(false)
                .build();

        when(userAuthProviderRepository.findByProviderUserId("cust@hotel.com")).thenReturn(Optional.of(customerAuth));
        when(voucherRepository.findByCodeIgnoreCaseAndIsDeletedFalse("VIP20")).thenReturn(Optional.of(voucher));
        when(voucherUsageRepository.countByVoucher_VoucherIdAndUser_IdAndStatus(20L, 3L, VoucherUsageStatusEnum.APPLIED))
                .thenReturn(0L);

        VoucherValidateRequestDTO req = VoucherValidateRequestDTO.builder()
                .code("vip20")
                .accommodationId(10L)
                .orderAmount(new BigDecimal("1000000.00"))
                .build();

        VoucherValidateResponseDTO res = voucherService.validateVoucher("cust@hotel.com", req);
        assertTrue(res.isValid());
        assertEquals(new BigDecimal("150000.00"), res.getDiscountAmount());
        assertEquals(new BigDecimal("850000.00"), res.getFinalAmount());
    }

    @Test
    @DisplayName("Redeem phát VoucherRedeemedEvent và Release hoàn quota + phát VoucherReleasedEvent")
    void redeemAndReleaseVoucherLifecycle() {
        Voucher voucher = Voucher.builder()
                .voucherId(30L)
                .code("FIX100K")
                .scope(VoucherScopeEnum.PLATFORM)
                .discountType(VoucherDiscountTypeEnum.FIXED_AMOUNT)
                .discountValue(new BigDecimal("100000.00"))
                .minOrderValue(new BigDecimal("300000.00"))
                .totalQuota(3)
                .usedCount(0)
                .maxUsagePerUser(1)
                .startAt(now.minusHours(1))
                .endAt(now.plusDays(2))
                .status(StatusEnum.ACTIVE)
                .isDeleted(false)
                .build();

        Booking booking = new Booking();
        booking.setBookingId(777L);

        when(voucherRepository.findByCodeForUpdate("FIX100K")).thenReturn(Optional.of(voucher));
        when(voucherUsageRepository.countByVoucher_VoucherIdAndUser_IdAndStatus(30L, 3L, VoucherUsageStatusEnum.APPLIED))
                .thenReturn(0L);
        when(voucherRepository.save(any(Voucher.class))).thenAnswer(inv -> inv.getArgument(0));
        when(voucherUsageRepository.save(any(VoucherUsage.class))).thenAnswer(inv -> inv.getArgument(0));

        BigDecimal discount = voucherService.redeemVoucherForBooking(
                "FIX100K", customerAuth.getUser(), booking, 10L, new BigDecimal("1000000.00"));

        assertEquals(new BigDecimal("100000.00"), discount);
        assertEquals(1, voucher.getUsedCount());
        verify(eventPublisher).publishEvent(any(VoucherRedeemedEvent.class));

        VoucherUsage appliedUsage = VoucherUsage.builder()
                .voucherUsageId(1L)
                .voucher(voucher)
                .booking(booking)
                .user(customerAuth.getUser())
                .discountAmount(discount)
                .status(VoucherUsageStatusEnum.APPLIED)
                .build();

        when(voucherUsageRepository.findByBooking_BookingIdAndStatus(777L, VoucherUsageStatusEnum.APPLIED))
                .thenReturn(Optional.of(appliedUsage));
        when(voucherRepository.findByIdForUpdate(30L)).thenReturn(Optional.of(voucher));

        voucherService.releaseVoucherForBooking(777L, "BOOKING_EXPIRED");

        assertEquals(0, voucher.getUsedCount());
        assertEquals(VoucherUsageStatusEnum.RELEASED, appliedUsage.getStatus());
        assertNotNull(appliedUsage.getReleasedAt());
        verify(eventPublisher).publishEvent(any(VoucherReleasedEvent.class));
    }

    @Test
    @DisplayName("Từ chối voucher khi không khớp cơ sở hoặc chưa đạt đơn tối thiểu")
    void rejectMismatchScopeAndMinOrder() {
        Voucher voucher = Voucher.builder()
                .voucherId(40L)
                .code("HOTEL10")
                .scope(VoucherScopeEnum.ACCOMMODATION)
                .accommodation(hotel)
                .discountType(VoucherDiscountTypeEnum.FIXED_AMOUNT)
                .discountValue(new BigDecimal("50000.00"))
                .minOrderValue(new BigDecimal("500000.00"))
                .totalQuota(5)
                .usedCount(0)
                .maxUsagePerUser(1)
                .startAt(now.minusHours(1))
                .endAt(now.plusDays(1))
                .status(StatusEnum.ACTIVE)
                .isDeleted(false)
                .build();

        when(userAuthProviderRepository.findByProviderUserId("cust@hotel.com")).thenReturn(Optional.of(customerAuth));
        when(voucherRepository.findByCodeIgnoreCaseAndIsDeletedFalse("HOTEL10")).thenReturn(Optional.of(voucher));

        BadRequestException scopeEx = assertThrows(BadRequestException.class, () ->
                voucherService.validateVoucher("cust@hotel.com", VoucherValidateRequestDTO.builder()
                        .code("HOTEL10").accommodationId(999L).orderAmount(new BigDecimal("600000")).build()));
        assertEquals("VOUCHER_SCOPE_MISMATCH", scopeEx.getErrorCode());

        BadRequestException minOrderEx = assertThrows(BadRequestException.class, () ->
                voucherService.validateVoucher("cust@hotel.com", VoucherValidateRequestDTO.builder()
                        .code("HOTEL10").accommodationId(10L).orderAmount(new BigDecimal("200000")).build()));
        assertEquals("VOUCHER_MIN_ORDER_NOT_MET", minOrderEx.getErrorCode());
    }
}
