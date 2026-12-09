package com.example.hotelbooking.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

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
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import com.example.hotelbooking.config.ZaloPayProperties;
import com.example.hotelbooking.controller.AccommodationController;
import com.example.hotelbooking.controller.UserController;
import com.example.hotelbooking.dto.accommodation.AccommodationRequestDTO;
import com.example.hotelbooking.dto.device.DeviceRegistrationRequest;
import com.example.hotelbooking.dto.user.UserResponseDTO;
import com.example.hotelbooking.dto.zalopay.CreateOrderRequest;
import com.example.hotelbooking.enums.AccommodationStaffRoleEnum;
import com.example.hotelbooking.enums.BookingStatusEnum;
import com.example.hotelbooking.enums.StatusEnum;
import com.example.hotelbooking.enums.UserRoleEnum;
import com.example.hotelbooking.exception.AccessDeniedException;
import com.example.hotelbooking.exception.ConflictException;
import com.example.hotelbooking.model.Accommodation;
import com.example.hotelbooking.model.AccommodationStaff;
import com.example.hotelbooking.model.Booking;
import com.example.hotelbooking.model.Room;
import com.example.hotelbooking.model.RoomType;
import com.example.hotelbooking.model.User;
import com.example.hotelbooking.model.UserAuthProvider;
import com.example.hotelbooking.payment.PaymentGatewayFactory;
import com.example.hotelbooking.repository.AccommodationRepository;
import com.example.hotelbooking.repository.BookingRepository;
import com.example.hotelbooking.repository.DeviceRepository;
import com.example.hotelbooking.repository.LocationRepository;
import com.example.hotelbooking.repository.PaymentRepository;
import com.example.hotelbooking.repository.RoomRepository;
import com.example.hotelbooking.repository.RoomTypeRepository;
import com.example.hotelbooking.repository.UserAuthProviderRepository;
import com.example.hotelbooking.repository.UserRepository;
import com.example.hotelbooking.service.AccommodationService;
import com.example.hotelbooking.service.BookingService;
import com.example.hotelbooking.service.DeviceService;
import com.example.hotelbooking.service.FcmService;
import com.example.hotelbooking.service.FileUploadService;
import com.example.hotelbooking.service.RefundService;
import com.example.hotelbooking.service.RoomTypeService;
import com.example.hotelbooking.service.UserService;
import com.example.hotelbooking.service.ZaloPayService;
import org.springframework.context.ApplicationEventPublisher;

@ExtendWith(MockitoExtension.class)
@DisplayName("Unit Tests for IDOR Patches & 4-Role RBAC Matrix (HBV2-10)")
class RbacAndIdorSecurityTest {

    @Mock
    private UserService mockUserService;

    @Mock
    private AccommodationService mockAccommodationService;

    @Mock
    private BookingRepository bookingRepository;

    @Mock
    private PaymentRepository paymentRepository;

    @Mock
    private PaymentGatewayFactory paymentGatewayFactory;

    @Mock
    private RefundService refundService;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    @Mock
    private DeviceRepository deviceRepository;

    @Mock
    private UserAuthProviderRepository userAuthProviderRepository;

    @Mock
    private AccommodationRepository accommodationRepository;

    @Mock
    private LocationRepository locationRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private RoomTypeRepository roomTypeRepository;

    @Mock
    private RoomRepository roomRepository;

    @Mock
    private FileUploadService fileUploadService;

    @Mock
    private FcmService fcmService;

    @InjectMocks
    private ZaloPayService zaloPayService;

    @InjectMocks
    private DeviceService deviceService;
    @Mock
    private com.example.hotelbooking.service.VoucherService voucherService;

    private UserController userController;
    private AccommodationController accommodationController;
    private AccommodationService accommodationService;
    private RoomTypeService roomTypeService;
    private BookingService bookingService;

    private Accommodation hotel;
    private RoomType roomType;
    private Room room;

    @BeforeEach
    void setUp() {
        userController = new UserController(mockUserService);
        accommodationController = new AccommodationController(mockAccommodationService);
        accommodationService = new AccommodationService(
                accommodationRepository, userRepository, locationRepository, userAuthProviderRepository, fileUploadService);
        roomTypeService = new RoomTypeService(
                roomTypeRepository, userAuthProviderRepository, accommodationRepository, fileUploadService);
        bookingService = new BookingService(
                bookingRepository, roomTypeRepository, roomRepository, userRepository, userAuthProviderRepository,
                fcmService, voucherService);

        hotel = new Accommodation();
        hotel.setAccommodationId(10L);
        hotel.setAccommodationName("Grand Saigon");

        roomType = new RoomType();
        roomType.setRoomtypeId(100L);
        roomType.setName("Deluxe");
        roomType.setPrice(1200000.0);
        roomType.setAccommodation(hotel);

        room = new Room();
        room.setRoomId(500L);
        room.setName("201");
        room.setRoomType(roomType);
    }

    private UserAuthProvider buildStaffProvider(String email, Long userId, AccommodationStaffRoleEnum staffRole, StatusEnum staffStatus) {
        User u = new User();
        u.setId(userId);
        u.setEmail(email);
        u.setRole(UserRoleEnum.ROLE_HOST);
        u.setStatus(StatusEnum.ACTIVE);
        u.setIsActive(true);
        u.setIsDeleted(false);

        AccommodationStaff staff = new AccommodationStaff();
        staff.setAccommodation(hotel);
        staff.setUser(u);
        staff.setRole(staffRole);
        staff.setStatus(staffStatus);
        staff.setIsDeleted(false);
        u.setAccommodationStaffs(List.of(staff));

        UserAuthProvider provider = new UserAuthProvider();
        provider.setProviderUserId(email);
        provider.setUser(u);
        return provider;
    }

    @Test
    @DisplayName("IDOR /users/{id}: Khách hàng xem hồ sơ của người dùng khác bị chặn 403, chính chủ hoặc Admin xem thành công")
    void getUserById_blocksOtherUser_allowsOwnerAndAdmin() {
        CustomUserDetails customer1 = CustomUserDetails.builder()
                .userId(1L)
                .providerId("c1@test.com")
                .authorities(List.of(new SimpleGrantedAuthority("ROLE_CUSTOMER")))
                .build();

        assertThrows(AccessDeniedException.class,
                () -> userController.getUserById(customer1, 2L));

        when(mockUserService.getUserById(1L)).thenReturn(UserResponseDTO.builder().id(1L).email("c1@test.com").build());
        assertNotNull(userController.getUserById(customer1, 1L).getBody());

        CustomUserDetails admin = CustomUserDetails.builder()
                .userId(99L)
                .providerId("admin@test.com")
                .authorities(List.of(new SimpleGrantedAuthority("ROLE_ADMIN")))
                .build();
        when(mockUserService.getUserById(2L)).thenReturn(UserResponseDTO.builder().id(2L).email("c2@test.com").build());
        assertNotNull(userController.getUserById(admin, 2L).getBody());
    }

    @Test
    @DisplayName("IDOR & Hold Expiry /zalopay/create-order: Chặn 403 khi thanh toán đơn người khác và 409 khi đơn đã quá hạn giữ chỗ")
    void zaloPayCreateOrder_blocksNonOwnerAndExpiredHold() {
        User owner = new User();
        owner.setId(10L);

        Booking booking = new Booking();
        booking.setBookingId(777L);
        booking.setUser(owner);
        booking.setStatus(BookingStatusEnum.WAITING_FOR_PAYMENT);
        booking.setFinalPrice(1500000.0);
        booking.setExpiredAt(LocalDateTime.now().plusMinutes(5));

        when(bookingRepository.findById(777L)).thenReturn(Optional.of(booking));

        CreateOrderRequest req = new CreateOrderRequest();
        req.setBookingId(777L);
        req.setDescription("Pay booking");

        // Người dùng khác (id=99L) cố tình tạo lệnh thanh toán cho booking 777L -> 403
        assertThrows(AccessDeniedException.class,
                () -> zaloPayService.createOrder(99L, "attacker@test.com", req));

        // Chính chủ nhưng đơn đã quá hạn giữ chỗ -> tự chuyển EXPIRED & trả 409
        booking.setExpiredAt(LocalDateTime.now().minusSeconds(10));
        assertThrows(ConflictException.class,
                () -> zaloPayService.createOrder(10L, "owner@test.com", req));
        assertEquals(BookingStatusEnum.EXPIRED, booking.getStatus());
        verify(bookingRepository).save(booking);
    }

    @Test
    @DisplayName("IDOR /devices/refresh: Chặn 403 khi giả mạo userId hoặc cập nhật FCM token thiết bị của người khác")
    void deviceRefresh_blocksSpoofedUserIdAndOtherUsersDevice() {
        User user1 = new User();
        user1.setId(1L);
        UserAuthProvider p1 = new UserAuthProvider();
        p1.setProviderUserId("u1@test.com");
        p1.setUser(user1);

        when(userAuthProviderRepository.findByProviderUserId("u1@test.com")).thenReturn(Optional.of(p1));

        DeviceRegistrationRequest spoofedReq = new DeviceRegistrationRequest();
        spoofedReq.setUserId(2L);
        spoofedReq.setDeviceType("dev-other");
        spoofedReq.setFcmToken("token-xyz");

        assertThrows(AccessDeniedException.class,
                () -> deviceService.refreshDevice("u1@test.com", spoofedReq));

        DeviceRegistrationRequest otherDeviceReq = new DeviceRegistrationRequest();
        otherDeviceReq.setUserId(1L);
        otherDeviceReq.setDeviceType("dev-owned-by-user2");
        otherDeviceReq.setFcmToken("token-xyz");

        when(deviceRepository.findFirstByUser_IdAndDeviceType(1L, "dev-owned-by-user2")).thenReturn(Optional.empty());
        when(deviceRepository.existsByDeviceType("dev-owned-by-user2")).thenReturn(true);

        assertThrows(AccessDeniedException.class,
                () -> deviceService.refreshDevice("u1@test.com", otherDeviceReq));
    }

    @Test
    @DisplayName("RBAC 4 vai trò: Lễ tân (ROLE_RECEPTIONIST) được Check-in/Check-out nhưng bị chặn 403 khi sửa KS, sửa giá phòng, hủy đơn hoặc xem doanh thu")
    void receptionist_allowedCheckInOut_blockedFromManagementAndRevenue() {
        UserAuthProvider receptionistProvider = buildStaffProvider(
                "reception@hotel.com", 5L, AccommodationStaffRoleEnum.ROLE_RECEPTIONIST, StatusEnum.ACTIVE);

        when(userAuthProviderRepository.findByProviderUserId("reception@hotel.com"))
                .thenReturn(Optional.of(receptionistProvider));
        when(accommodationRepository.findById(10L)).thenReturn(Optional.of(hotel));
        when(roomTypeRepository.findById(100L)).thenReturn(Optional.of(roomType));

        // 1. Sửa khách sạn -> 403
        assertThrows(AccessDeniedException.class,
                () -> accommodationService.updateAccommodation("reception@hotel.com", 10L, new AccommodationRequestDTO()));

        // 2. Đổi giá / giảm giá phòng -> 403
        assertThrows(AccessDeniedException.class,
                () -> roomTypeService.patchRoomType("reception@hotel.com", 100L, 500000.0, 20.0));

        // 3. Xem doanh thu -> 403
        assertThrows(AccessDeniedException.class,
                () -> bookingService.getTodayRevenue("reception@hotel.com", 10L));
        assertThrows(AccessDeniedException.class,
                () -> bookingService.getMonthlyRevenue("reception@hotel.com", 10L, 2026));

        // 4. Vận hành Check-in -> Thành công; nhưng tự ý CANCELED -> 403
        Booking booking = new Booking();
        booking.setBookingId(900L);
        booking.setRoom(room);
        booking.setStatus(BookingStatusEnum.CONFIRMED);
        when(bookingRepository.findById(900L)).thenReturn(Optional.of(booking));

        var checkedIn = bookingService.updateBookingStatus("reception@hotel.com", 900L, BookingStatusEnum.CHECKED_IN);
        assertEquals("CHECKED_IN", checkedIn.getStatus());

        assertThrows(AccessDeniedException.class,
                () -> bookingService.updateBookingStatus("reception@hotel.com", 900L, BookingStatusEnum.CANCELED));
    }

    @Test
    @DisplayName("RBAC Staff INACTIVE: Quản lý có trạng thái nhân sự INACTIVE bị chặn 403 ngay lập tức")
    void inactiveManager_blockedImmediately() {
        UserAuthProvider inactiveManager = buildStaffProvider(
                "inactive.mgr@hotel.com", 6L, AccommodationStaffRoleEnum.ROLE_MANAGER, StatusEnum.INACTIVE);

        when(userAuthProviderRepository.findByProviderUserId("inactive.mgr@hotel.com"))
                .thenReturn(Optional.of(inactiveManager));
        when(roomTypeRepository.findById(100L)).thenReturn(Optional.of(roomType));

        assertThrows(AccessDeniedException.class,
                () -> roomTypeService.patchRoomType("inactive.mgr@hotel.com", 100L, 900000.0, 5.0));
        assertThrows(AccessDeniedException.class,
                () -> bookingService.getTodayGuests("inactive.mgr@hotel.com", 10L));
    }

    @Test
    @DisplayName("Chống dò quét dữ liệu xóa mềm: Anonymous & Customer truyền includeDeleted=true hoặc isDeleted=true bị chặn 403")
    void includeDeletedAndIsDeleted_blockedForAnonymousAndCustomer() {
        assertThrows(AccessDeniedException.class,
                () -> accommodationController.getAllAccommodations(null, 0, 10, null, null, null, null, true));

        CustomUserDetails customer = CustomUserDetails.builder()
                .userId(1L)
                .providerId("c1@test.com")
                .authorities(List.of(new SimpleGrantedAuthority("ROLE_CUSTOMER")))
                .build();

        assertThrows(AccessDeniedException.class,
                () -> accommodationController.getAllAccommodations(customer, 0, 10, null, null, null, null, true));

        when(roomTypeRepository.findById(100L)).thenReturn(Optional.of(roomType));
        assertThrows(AccessDeniedException.class,
                () -> roomTypeService.getRoomsByRoomType(null, 100L, true));
    }
}
