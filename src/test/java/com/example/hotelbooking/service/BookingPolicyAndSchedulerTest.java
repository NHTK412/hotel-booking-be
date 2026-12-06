package com.example.hotelbooking.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.lang.reflect.Method;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.example.hotelbooking.dto.booking.BookingDetailDTO;
import com.example.hotelbooking.dto.booking.BookingRequestDTO;
import com.example.hotelbooking.enums.AccommodationStaffRoleEnum;
import com.example.hotelbooking.enums.BookingStatusEnum;
import com.example.hotelbooking.enums.StatusEnum;
import com.example.hotelbooking.enums.UserRoleEnum;
import com.example.hotelbooking.exception.BadRequestException;
import com.example.hotelbooking.model.Accommodation;
import com.example.hotelbooking.model.AccommodationStaff;
import com.example.hotelbooking.model.Booking;
import com.example.hotelbooking.model.Device;
import com.example.hotelbooking.model.Room;
import com.example.hotelbooking.model.RoomType;
import com.example.hotelbooking.model.User;
import com.example.hotelbooking.model.UserAuthProvider;
import com.example.hotelbooking.repository.BookingRepository;
import com.example.hotelbooking.repository.RoomRepository;
import com.example.hotelbooking.repository.RoomTypeRepository;
import com.example.hotelbooking.repository.UserAuthProviderRepository;
import com.example.hotelbooking.repository.UserRepository;
import com.example.hotelbooking.util.BookingPolicyConstants;

import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;

@ExtendWith(MockitoExtension.class)
@DisplayName("Unit Tests for Standard 14:00/12:00 Hours, 15m Hold, ShedLock & Cron/Report Fixes (HBV2-15)")
class BookingPolicyAndSchedulerTest {

    @Mock
    private BookingRepository bookingRepository;
    @Mock
    private RoomTypeRepository roomTypeRepository;
    @Mock
    private RoomRepository roomRepository;
    @Mock
    private UserRepository userRepository;
    @Mock
    private UserAuthProviderRepository userAuthProviderRepository;
    @Mock
    private FcmService fcmService;

    @InjectMocks
    private BookingService bookingService;

    private Accommodation hotel;
    private Room room;
    private User customer;
    private UserAuthProvider customerProvider;

    @BeforeEach
    void setUp() {
        hotel = new Accommodation();
        hotel.setAccommodationId(10L);
        hotel.setAccommodationName("Sunset Hotel");
        hotel.setIsDeleted(false);

        RoomType rt = new RoomType();
        rt.setRoomtypeId(100L);
        rt.setName("Standard");
        rt.setPrice(500000.0);
        rt.setDiscount(0.0);
        rt.setAccommodation(hotel);

        room = new Room();
        room.setRoomId(501L);
        room.setName("101");
        room.setRoomType(rt);

        customer = new User();
        customer.setId(1L);
        customer.setName("Customer");
        customer.setEmail("cust@test.com");
        customer.setRole(UserRoleEnum.ROLE_CUSTOMER);

        customerProvider = new UserAuthProvider();
        customerProvider.setProviderUserId("cust@test.com");
        customerProvider.setUser(customer);
    }

    @Test
    @DisplayName("Chuẩn hóa giờ 14:00 Check-in / 12:00 Check-out và Hold 15 phút (Asia/Ho_Chi_Minh)")
    void createBooking_usesStandard1400CheckIn1200CheckOutAnd15MinHold() {
        LocalDate d1 = LocalDate.now(BookingPolicyConstants.SYSTEM_ZONE_ID).plusDays(2);
        LocalDate d2 = d1.plusDays(1);

        BookingRequestDTO req = BookingRequestDTO.builder()
                .roomTypeId(100L)
                .customerName("Customer")
                .customerPhone("0901234567")
                .customerEmail("cust@test.com")
                .checkInDate(d1)
                .checkOutDate(d2)
                .build();

        when(roomRepository.findFirstAvailableRoomForUpdateSkipLocked(eq(100L), any(), any()))
                .thenReturn(Optional.of(room));
        when(bookingRepository.existsOverlappingBooking(eq(501L), any(), any())).thenReturn(false);
        when(userAuthProviderRepository.findByProviderUserId("cust@test.com"))
                .thenReturn(Optional.of(customerProvider));

        ArgumentCaptor<Booking> bookingCaptor = ArgumentCaptor.forClass(Booking.class);
        BookingDetailDTO res = bookingService.createBooking("cust@test.com", req);

        verify(bookingRepository).save(bookingCaptor.capture());
        Booking saved = bookingCaptor.getValue();

        assertEquals(14, saved.getCheckInAt().getHour());
        assertEquals(0, saved.getCheckInAt().getMinute());
        assertEquals(12, saved.getCheckOutAt().getHour());
        assertEquals(0, saved.getCheckOutAt().getMinute());
        assertNotNull(saved.getExpiredAt());
        assertTrue(saved.getExpiredAt().isAfter(LocalDateTime.now(BookingPolicyConstants.SYSTEM_ZONE_ID).plusMinutes(13)));
        assertEquals(d1.atTime(14, 0), res.getCheckInAt());
        assertEquals(d2.atTime(12, 0), res.getCheckOutAt());
    }

    @Test
    @DisplayName("Chặn đặt quá 30 đêm hoặc đặt trước quá 365 ngày")
    void createBooking_enforcesMaxNightsAndMaxAdvanceDays() {
        LocalDate today = LocalDate.now(BookingPolicyConstants.SYSTEM_ZONE_ID);

        BookingRequestDTO tooManyNights = BookingRequestDTO.builder()
                .roomTypeId(100L).customerName("A").customerPhone("0901234567").customerEmail("a@b.com")
                .checkInDate(today.plusDays(1))
                .checkOutDate(today.plusDays(35))
                .build();
        assertThrows(BadRequestException.class, () -> bookingService.createBooking("cust@test.com", tooManyNights));

        BookingRequestDTO tooFarAhead = BookingRequestDTO.builder()
                .roomTypeId(100L).customerName("A").customerPhone("0901234567").customerEmail("a@b.com")
                .checkInDate(today.plusDays(370))
                .checkOutDate(today.plusDays(372))
                .build();
        assertThrows(BadRequestException.class, () -> bookingService.createBooking("cust@test.com", tooFarAhead));
    }

    @Test
    @DisplayName("getTodayGuests phải đếm khách đang lưu trú (CHECKED_IN) thay vì PENDING")
    void getTodayGuests_countsCheckedInGuests() {
        User staffUser = new User();
        staffUser.setId(2L);
        staffUser.setRole(UserRoleEnum.ROLE_HOST);
        staffUser.setStatus(StatusEnum.ACTIVE);
        staffUser.setIsActive(true);
        staffUser.setIsDeleted(false);

        AccommodationStaff staff = new AccommodationStaff();
        staff.setAccommodation(hotel);
        staff.setUser(staffUser);
        staff.setRole(AccommodationStaffRoleEnum.ROLE_RECEPTIONIST);
        staff.setStatus(StatusEnum.ACTIVE);
        staff.setIsDeleted(false);
        staffUser.setAccommodationStaffs(List.of(staff));

        UserAuthProvider p = new UserAuthProvider();
        p.setProviderUserId("rec@hotel.com");
        p.setUser(staffUser);

        when(userAuthProviderRepository.findByProviderUserId("rec@hotel.com")).thenReturn(Optional.of(p));
        when(bookingRepository.countGuestsInPeriod(eq(10L), eq(BookingStatusEnum.CHECKED_IN), any(), any()))
                .thenReturn(4L);

        assertEquals(4L, bookingService.getTodayGuests("rec@hotel.com", 10L));
    }

    @Test
    @DisplayName("notificationForTodayCheckIns: Quét đúng ngày hôm nay và lỗi FCM 1 đơn không làm dừng đơn khác")
    void notificationForTodayCheckIns_isolatesPerBookingFailures() throws Exception {
        User u1 = new User();
        Device d1 = new Device();
        d1.setFcmToken("bad-token");
        u1.setDevices(List.of(d1));

        User u2 = new User();
        Device d2 = new Device();
        d2.setFcmToken("good-token");
        u2.setDevices(List.of(d2));

        Booking b1 = new Booking();
        b1.setBookingId(1L);
        b1.setCustomerName("Guest 1");
        b1.setUser(u1);

        Booking b2 = new Booking();
        b2.setBookingId(2L);
        b2.setCustomerName("Guest 2");
        b2.setUser(u2);

        when(bookingRepository.findByStatusInAndCheckInAtGreaterThanEqualAndCheckInAtLessThan(any(), any(), any()))
                .thenReturn(List.of(b1, b2));
        doThrow(new RuntimeException("FCM down")).when(fcmService)
                .sendNotification(any(), any(), eq("bad-token"));

        bookingService.notificationForTodayCheckIns();

        verify(fcmService).sendNotification(any(), any(), eq("good-token"));
    }

    @Test
    @DisplayName("Mọi @Scheduled job đều được bảo vệ bởi @SchedulerLock (ShedLock)")
    void scheduledJobs_haveSchedulerLockAnnotation() throws NoSuchMethodException {
        Method expire = BookingService.class.getMethod("expirePendingBookings");
        Method remind = BookingService.class.getMethod("notificationForTodayCheckIns");
        Method cleanup = FileUploadService.class.getMethod("cleanupOrphanMediaAssets");

        assertNotNull(expire.getAnnotation(SchedulerLock.class));
        assertNotNull(remind.getAnnotation(SchedulerLock.class));
        assertNotNull(cleanup.getAnnotation(SchedulerLock.class));
    }
}
