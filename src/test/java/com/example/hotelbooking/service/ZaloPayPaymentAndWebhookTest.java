package com.example.hotelbooking.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Optional;

import org.json.JSONObject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

import com.example.hotelbooking.dto.zalopay.CreateOrderRequest;
import com.example.hotelbooking.dto.zalopay.ZaloPayResponseDTO;
import com.example.hotelbooking.enums.BookingStatusEnum;
import com.example.hotelbooking.enums.PaymentStatusEnum;
import com.example.hotelbooking.enums.ProviderEnum;
import com.example.hotelbooking.event.LatePaymentDetectedEvent;
import com.example.hotelbooking.event.PaymentSucceededEvent;
import com.example.hotelbooking.model.Accommodation;
import com.example.hotelbooking.model.Booking;
import com.example.hotelbooking.model.Payment;
import com.example.hotelbooking.model.Room;
import com.example.hotelbooking.model.RoomType;
import com.example.hotelbooking.model.User;
import com.example.hotelbooking.payment.PaymentGatewayAdapter;
import com.example.hotelbooking.payment.PaymentGatewayFactory;
import com.example.hotelbooking.repository.BookingRepository;
import com.example.hotelbooking.repository.PaymentRepository;
import com.example.hotelbooking.util.BookingPolicyConstants;

@ExtendWith(MockitoExtension.class)
@DisplayName("Unit Tests for Payment Strategy, ZaloPay Idempotency & Late Webhook Protection (HBV2-18)")
class ZaloPayPaymentAndWebhookTest {

    @Mock
    private BookingRepository bookingRepository;
    @Mock
    private PaymentRepository paymentRepository;
    @Mock
    private PaymentGatewayFactory paymentGatewayFactory;
    @Mock
    private PaymentGatewayAdapter zaloPayAdapter;
    @Mock
    private RefundService refundService;
    @Mock
    private ApplicationEventPublisher eventPublisher;

    private ZaloPayService zaloPayService;
    private Booking booking;
    private Payment payment;

    @BeforeEach
    void setUp() {
        zaloPayService = new ZaloPayService(
                bookingRepository, paymentRepository, paymentGatewayFactory, refundService, eventPublisher);

        User owner = new User();
        owner.setId(10L);

        Accommodation acc = new Accommodation();
        acc.setAccommodationName("Grand Hotel");
        acc.setAddress("123 Le Loi");

        RoomType rt = new RoomType();
        rt.setName("Deluxe");
        rt.setAccommodation(acc);

        Room room = new Room();
        room.setName("101");
        room.setRoomType(rt);

        booking = new Booking();
        booking.setBookingId(500L);
        booking.setUser(owner);
        booking.setRoom(room);
        booking.setCustomerName("Nguyen Van A");
        booking.setCustomerEmail("a@test.com");
        booking.setFinalPrice(1200000.0);
        booking.setStatus(BookingStatusEnum.WAITING_FOR_PAYMENT);
        booking.setExpiredAt(LocalDateTime.now(BookingPolicyConstants.SYSTEM_ZONE_ID).plusMinutes(10));

        payment = new Payment();
        payment.setPaymentId(900L);
        payment.setBooking(booking);
        payment.setProvider(ProviderEnum.ZALOPAY);
        payment.setProviderTransId("261206_abcd1234_500");
        payment.setAmount(1200000.0);
        payment.setStatus(PaymentStatusEnum.PENDING);
        payment.setOrderUrl("https://sb.zalopay.vn/order/123");
    }

    @Test
    @DisplayName("Idempotency Key: Gọi createOrder 2 lần với cùng idempotencyKey trả về link cũ, không gọi lại cổng thanh toán")
    void createOrder_withIdempotencyKey_returnsCachedOrder() {
        CreateOrderRequest req = new CreateOrderRequest();
        req.setBookingId(500L);
        req.setIdempotencyKey("idem-key-123");

        when(bookingRepository.findById(500L)).thenReturn(Optional.of(booking));
        when(paymentRepository.findFirstByBooking_BookingIdAndIdempotencyKeyAndCreateAtAfterOrderByCreateAtDesc(
                eq(500L), eq("idem-key-123"), any())).thenReturn(Optional.of(payment));

        ZaloPayResponseDTO res = zaloPayService.createOrder(10L, "owner@test.com", req);

        assertEquals(1, res.getReturnCode());
        assertEquals("https://sb.zalopay.vn/order/123", res.getOrderUrl());
        verify(paymentGatewayFactory, never()).getAdapter(any());
    }

    @Test
    @DisplayName("Duplicate IPN: Gửi callback nhiều lần cho giao dịch đã SUCCESS chỉ xử lý đúng 1 lần và không gửi trùng event")
    void handleCallback_duplicateIpn_isIdempotent() {
        String dataStr = "{\"app_trans_id\":\"261206_abcd1234_500\",\"amount\":1200000}";
        when(paymentGatewayFactory.getAdapter(ProviderEnum.ZALOPAY)).thenReturn(zaloPayAdapter);
        when(zaloPayAdapter.verifyCallbackMac(dataStr, "valid-mac")).thenReturn(true);
        when(paymentRepository.findByProviderAndProviderTransIdForUpdate(ProviderEnum.ZALOPAY, "261206_abcd1234_500"))
                .thenReturn(Optional.of(payment));
        when(bookingRepository.findById(500L)).thenReturn(Optional.of(booking));

        JSONObject first = zaloPayService.handleCallback(dataStr, "valid-mac");
        assertEquals(1, first.getInt("return_code"));
        assertEquals(PaymentStatusEnum.SUCCESS, payment.getStatus());
        assertEquals(BookingStatusEnum.CONFIRMED, booking.getStatus());

        // Lần 2 (Duplicate IPN)
        JSONObject second = zaloPayService.handleCallback(dataStr, "valid-mac");
        assertEquals(1, second.getInt("return_code"));

        verify(eventPublisher, times(1)).publishEvent(any(PaymentSucceededEvent.class));
    }

    @Test
    @DisplayName("Late Webhook: Booking đã EXPIRED tuyệt đối không mở lại, tự chuyển Payment -> REFUND_PENDING & tạo Refund 100%")
    void handleCallback_lateWebhookOnExpiredBooking_triggersFullRefundWithoutReopening() {
        booking.setStatus(BookingStatusEnum.EXPIRED);
        String dataStr = "{\"app_trans_id\":\"261206_abcd1234_500\",\"amount\":1200000}";

        when(paymentGatewayFactory.getAdapter(ProviderEnum.ZALOPAY)).thenReturn(zaloPayAdapter);
        when(zaloPayAdapter.verifyCallbackMac(dataStr, "valid-mac")).thenReturn(true);
        when(paymentRepository.findByProviderAndProviderTransIdForUpdate(ProviderEnum.ZALOPAY, "261206_abcd1234_500"))
                .thenReturn(Optional.of(payment));
        when(bookingRepository.findById(500L)).thenReturn(Optional.of(booking));

        JSONObject res = zaloPayService.handleCallback(dataStr, "valid-mac");

        assertEquals(1, res.getInt("return_code"));
        assertEquals(BookingStatusEnum.EXPIRED, booking.getStatus());
        assertEquals(PaymentStatusEnum.REFUND_PENDING, payment.getStatus());
        verify(refundService).createRefundRecord(
                booking, payment, 100, new BigDecimal("1200000.00"), "LATE_PAYMENT_AFTER_EXPIRY");
        verify(eventPublisher).publishEvent(any(LatePaymentDetectedEvent.class));
    }

    @Test
    @DisplayName("Webhook Bảo mật: Sai chữ ký MAC hoặc sai lệch số tiền bị từ chối (-1)")
    void handleCallback_invalidMacOrAmountMismatch_rejected() {
        String dataStr = "{\"app_trans_id\":\"261206_abcd1234_500\",\"amount\":500000}";
        when(paymentGatewayFactory.getAdapter(ProviderEnum.ZALOPAY)).thenReturn(zaloPayAdapter);
        when(zaloPayAdapter.verifyCallbackMac(dataStr, "bad-mac")).thenReturn(false);

        JSONObject badMacRes = zaloPayService.handleCallback(dataStr, "bad-mac");
        assertEquals(-1, badMacRes.getInt("return_code"));

        when(zaloPayAdapter.verifyCallbackMac(dataStr, "valid-mac")).thenReturn(true);
        when(paymentRepository.findByProviderAndProviderTransIdForUpdate(ProviderEnum.ZALOPAY, "261206_abcd1234_500"))
                .thenReturn(Optional.of(payment));
        when(bookingRepository.findById(500L)).thenReturn(Optional.of(booking));

        JSONObject mismatchRes = zaloPayService.handleCallback(dataStr, "valid-mac");
        assertEquals(-1, mismatchRes.getInt("return_code"));
        assertEquals(PaymentStatusEnum.FAILED, payment.getStatus());
        assertEquals(BookingStatusEnum.WAITING_FOR_PAYMENT, booking.getStatus());
    }
}
