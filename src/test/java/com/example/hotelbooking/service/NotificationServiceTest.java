package com.example.hotelbooking.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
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
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;

import com.example.hotelbooking.dto.common.PagedResponse;
import com.example.hotelbooking.dto.notification.NotificationResponseDTO;
import com.example.hotelbooking.enums.NotificationTypeEnum;
import com.example.hotelbooking.event.BookingCanceledEvent;
import com.example.hotelbooking.event.BookingCreatedEvent;
import com.example.hotelbooking.event.LatePaymentDetectedEvent;
import com.example.hotelbooking.event.NotificationDispatchedEvent;
import com.example.hotelbooking.event.NotificationEventListener;
import com.example.hotelbooking.event.PaymentSucceededEvent;
import com.example.hotelbooking.event.RefundCompletedEvent;
import com.example.hotelbooking.event.RefundRequestedEvent;
import com.example.hotelbooking.exception.AccessDeniedException;
import com.example.hotelbooking.model.Booking;
import com.example.hotelbooking.model.Device;
import com.example.hotelbooking.model.Notification;
import com.example.hotelbooking.model.User;
import com.example.hotelbooking.model.UserAuthProvider;
import com.example.hotelbooking.repository.BookingRepository;
import com.example.hotelbooking.repository.DeviceRepository;
import com.example.hotelbooking.repository.NotificationRepository;
import com.example.hotelbooking.repository.UserAuthProviderRepository;
import com.example.hotelbooking.repository.UserRepository;
import com.google.firebase.messaging.FirebaseMessagingException;

@ExtendWith(MockitoExtension.class)
@DisplayName("Unit Tests for NotificationService & NotificationEventListener (HBV2-21)")
class NotificationServiceTest {

    @Mock
    private NotificationRepository notificationRepository;
    @Mock
    private UserRepository userRepository;
    @Mock
    private UserAuthProviderRepository userAuthProviderRepository;
    @Mock
    private DeviceRepository deviceRepository;
    @Mock
    private FcmService fcmService;
    @Mock
    private ApplicationEventPublisher eventPublisher;
    @Mock
    private BookingRepository bookingRepository;

    @InjectMocks
    private NotificationService notificationService;

    private User owner;
    private User intruder;
    private UserAuthProvider ownerAuth;
    private UserAuthProvider intruderAuth;

    @BeforeEach
    void setUp() {
        owner = new User();
        owner.setId(10L);
        ownerAuth = new UserAuthProvider();
        ownerAuth.setProviderUserId("owner@test.com");
        ownerAuth.setUser(owner);

        intruder = new User();
        intruder.setId(99L);
        intruderAuth = new UserAuthProvider();
        intruderAuth.setProviderUserId("intruder@test.com");
        intruderAuth.setUser(intruder);
    }

    @Test
    @DisplayName("createAndDispatch lưu DB và phát NotificationDispatchedEvent")
    void createAndDispatchSavesAndPublishesEvent() {
        when(userRepository.findById(10L)).thenReturn(Optional.of(owner));
        when(notificationRepository.save(any(Notification.class))).thenAnswer(inv -> {
            Notification n = inv.getArgument(0);
            n.setNotificationId(101L);
            return n;
        });

        NotificationResponseDTO res = notificationService.createAndDispatch(
                10L, NotificationTypeEnum.BOOKING_CONFIRMED, "Đã xác nhận", "Đơn #1 đã thanh toán", "BOOKING", 1L);

        assertNotNull(res);
        assertEquals(101L, res.getNotificationId());
        assertEquals(false, res.getIsRead());
        verify(eventPublisher).publishEvent(any(NotificationDispatchedEvent.class));
    }

    @Test
    @DisplayName("Chống IDOR khi markAsRead thông báo của người khác (403 AccessDeniedException)")
    void markAsReadPreventsIdor() {
        Notification n = Notification.builder()
                .notificationId(50L)
                .user(owner)
                .type(NotificationTypeEnum.BOOKING_CREATED)
                .title("Test")
                .body("Body")
                .isRead(false)
                .createdAt(LocalDateTime.now())
                .build();

        when(userAuthProviderRepository.findByProviderUserId("intruder@test.com")).thenReturn(Optional.of(intruderAuth));
        when(notificationRepository.findById(50L)).thenReturn(Optional.of(n));

        assertThrows(AccessDeniedException.class, () -> notificationService.markAsRead("intruder@test.com", 50L));

        when(userAuthProviderRepository.findByProviderUserId("owner@test.com")).thenReturn(Optional.of(ownerAuth));
        when(notificationRepository.save(any(Notification.class))).thenAnswer(inv -> inv.getArgument(0));

        NotificationResponseDTO read = notificationService.markAsRead("owner@test.com", 50L);
        assertTrue(read.getIsRead());
        assertNotNull(read.getReadAt());
    }

    @Test
    @DisplayName("Lọc danh sách thông báo theo isRead, đếm unread và markAllAsRead")
    void listUnreadCountAndMarkAllAsRead() {
        Notification n = Notification.builder()
                .notificationId(1L).user(owner).type(NotificationTypeEnum.SYSTEM)
                .title("T").body("B").isRead(false).createdAt(LocalDateTime.now()).build();

        when(userAuthProviderRepository.findByProviderUserId("owner@test.com")).thenReturn(Optional.of(ownerAuth));
        when(notificationRepository.findByUser_IdAndIsReadOrderByCreatedAtDesc(any(), any(), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(n)));
        when(notificationRepository.countByUser_IdAndIsReadFalse(10L)).thenReturn(3L);
        when(notificationRepository.markAllAsReadByUserId(any(), any())).thenReturn(3);

        PagedResponse<NotificationResponseDTO> page = notificationService.listNotifications("owner@test.com", false, 0, 10);
        assertEquals(1, page.getContent().size());
        assertEquals(3L, notificationService.getUnreadCount("owner@test.com"));
        assertEquals(3, notificationService.markAllAsRead("owner@test.com"));
    }

    @Test
    @DisplayName("FCM Retry thử lại tối đa 3 lần khi gặp lỗi và không ném exception")
    void fcmRetryUpToLimit() throws Exception {
        Device d = new Device();
        d.setFcmToken("token-abc");
        when(deviceRepository.findByUser_Id(10L)).thenReturn(List.of(d));
        when(fcmService.sendNotification(anyString(), anyString(), anyString()))
                .thenThrow(mock(FirebaseMessagingException.class));

        notificationService.dispatchFcmWithRetry(10L, "Title", "Body");

        verify(fcmService, times(NotificationService.NOTIFICATION_RETRY_LIMIT))
                .sendNotification("Title", "Body", "token-abc");
    }

    @Test
    @DisplayName("NotificationEventListener xử lý đủ các sự kiện Booking, Payment, Refund & LatePayment")
    void eventListenerHandlesAllDomainEvents() {
        NotificationService mockNotifService = mock(NotificationService.class);
        NotificationEventListener listener = new NotificationEventListener(mockNotifService, bookingRepository);

        Booking booking = new Booking();
        booking.setBookingId(200L);
        booking.setUser(owner);
        when(bookingRepository.findById(200L)).thenReturn(Optional.of(booking));

        listener.onBookingCreated(new BookingCreatedEvent(200L, 10L, "Hotel A", "Deluxe", 1000000.0));
        listener.onPaymentSucceeded(new PaymentSucceededEvent(200L, 1L, "tx1", "a@b.c", "A", "Hotel A", "Addr", "Deluxe", "101", 1000000.0));
        listener.onBookingCanceled(new BookingCanceledEvent(200L, 10L, false, 100, new BigDecimal("1000000"), "Reason"));
        listener.onRefundRequested(new RefundRequestedEvent(5L, 200L, 1L, new BigDecimal("1000000"), "Reason"));
        listener.onRefundCompleted(new RefundCompletedEvent(5L, 200L, 1L, new BigDecimal("1000000")));
        listener.onLatePaymentDetected(new LatePaymentDetectedEvent(200L, 1L, "tx1", new BigDecimal("1000000")));

        verify(mockNotifService, times(6)).createAndDispatch(any(), any(), anyString(), anyString(), anyString(), any());
    }
}
