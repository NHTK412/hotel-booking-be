package com.example.hotelbooking.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;

import com.example.hotelbooking.config.VnPayProperties;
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
import com.example.hotelbooking.payment.PaymentGatewayFactory;
import com.example.hotelbooking.payment.VnPayGatewayAdapter;
import com.example.hotelbooking.repository.BookingRepository;
import com.example.hotelbooking.repository.PaymentRepository;
import com.example.hotelbooking.util.BookingPolicyConstants;

@DisplayName("VNPay Payment Strategy, HMAC-SHA512, IPN Idempotent & Late Webhook Tests (HBV2-42)")
class VnPayPaymentServiceTest {

    private BookingRepository bookingRepository;
    private PaymentRepository paymentRepository;
    private RefundService refundService;
    private ApplicationEventPublisher eventPublisher;
    private VnPayGatewayAdapter vnPayAdapter;
    private ZaloPayService paymentService;

    @BeforeEach
    void setUp() {
        bookingRepository = mock(BookingRepository.class);
        paymentRepository = mock(PaymentRepository.class);
        refundService = mock(RefundService.class);
        eventPublisher = mock(ApplicationEventPublisher.class);

        VnPayProperties props = new VnPayProperties();
        props.setTmnCode("TESTTMN");
        props.setHashSecret("test-vnpay-hash-secret");
        props.setPayUrl("https://sandbox.vnpayment.vn/paymentv2/vpcpay.html");
        props.setReturnUrl("http://localhost:8080/api/payments/vnpay/return");
        props.setVersion("2.1.0");
        props.setCommand("pay");
        props.setOrderType("other");
        props.setLocale("vn");
        props.setExpireMinutes(15);

        vnPayAdapter = new VnPayGatewayAdapter(props);
        PaymentGatewayFactory factory = new PaymentGatewayFactory(List.of(vnPayAdapter));
        paymentService = new ZaloPayService(bookingRepository, paymentRepository, factory, refundService, eventPublisher);
    }

    private Booking buildSampleBooking(Long bookingId, Long userId, double finalPrice, BookingStatusEnum status) {
        User user = new User();
        user.setId(userId);

        Accommodation acc = new Accommodation();
        acc.setAccommodationId(10L);
        acc.setAccommodationName("Khách sạn Biển Xanh");
        acc.setAddress("123 Trần Phú, Nha Trang");

        RoomType rt = new RoomType();
        rt.setName("Deluxe Sea View");
        rt.setAccommodation(acc);

        Room room = new Room();
        room.setRoomId(30L);
        room.setName("P301");
        room.setRoomType(rt);

        Booking booking = new Booking();
        booking.setBookingId(bookingId);
        booking.setUser(user);
        booking.setRoom(room);
        booking.setFinalPrice(finalPrice);
        booking.setStatus(status);
        booking.setCustomerEmail("khach@example.com");
        booking.setCustomerName("Nguyễn Văn A");
        booking.setExpiredAt(LocalDateTime.now(BookingPolicyConstants.SYSTEM_ZONE_ID).plusMinutes(15));
        return booking;
    }

    private Map<String, String> buildSignedIpnParams(String txnRef, long amountVnd, String responseCode) {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("vnp_TmnCode", "TESTTMN");
        params.put("vnp_Amount", String.valueOf(amountVnd * 100L));
        params.put("vnp_BankCode", "NCB");
        params.put("vnp_OrderInfo", "Thanh toan dat phong");
        params.put("vnp_PayDate", "20261208140000");
        params.put("vnp_ResponseCode", responseCode);
        params.put("vnp_TransactionStatus", responseCode);
        params.put("vnp_TransactionNo", "14567890");
        params.put("vnp_TxnRef", txnRef);
        params.put("vnp_SecureHash", vnPayAdapter.signParams(params));
        return params;
    }

    @Test
    @DisplayName("Tạo URL thanh toán VNPay mặc định chứa đủ tham số chuẩn 2.1.0 và chữ ký HMAC-SHA512")
    void createOrder_defaultsToVnPay_andBuildsSignedUrl() {
        Booking booking = buildSampleBooking(101L, 1L, 1_500_000.0, BookingStatusEnum.WAITING_FOR_PAYMENT);
        when(bookingRepository.findById(101L)).thenReturn(Optional.of(booking));
        when(paymentRepository.save(any(Payment.class))).thenAnswer(inv -> inv.getArgument(0));

        CreateOrderRequest req = new CreateOrderRequest();
        req.setBookingId(101L);
        req.setDescription("Đặt phòng Khách sạn Biển Xanh #101");

        ZaloPayResponseDTO res = paymentService.createOrder(1L, "khach", req, "10.0.0.5");

        assertEquals(1, res.getReturnCode());
        assertEquals("VNPAY", res.getProvider());
        assertNotNull(res.getOrderUrl());
        assertEquals(res.getOrderUrl(), res.getPaymentUrl());
        assertTrue(res.getOrderUrl().startsWith("https://sandbox.vnpayment.vn/paymentv2/vpcpay.html?"));
        assertTrue(res.getOrderUrl().contains("vnp_TmnCode=TESTTMN"));
        assertTrue(res.getOrderUrl().contains("vnp_Amount=150000000"));
        assertTrue(res.getOrderUrl().contains("vnp_IpAddr=10.0.0.5"));
        assertTrue(res.getOrderUrl().contains("vnp_SecureHash="));
    }

    @Test
    @DisplayName("IPN VNPay sai chữ ký HMAC-SHA512 trả mã 97")
    void handleVnPayIpn_invalidSignature_returns97() {
        Map<String, String> params = buildSignedIpnParams("261208_abcd1234_101", 1_500_000L, "00");
        params.put("vnp_Amount", "100000"); // Giả mạo số tiền sau khi ký

        Map<String, String> res = paymentService.handleVnPayIpn(params);

        assertEquals("97", res.get("RspCode"));
        verify(paymentRepository, never()).findByProviderAndProviderTransIdForUpdate(any(), any());
    }

    @Test
    @DisplayName("IPN VNPay không tìm thấy giao dịch trả mã 01")
    void handleVnPayIpn_orderNotFound_returns01() {
        String txnRef = "261208_notfound_999";
        Map<String, String> params = buildSignedIpnParams(txnRef, 1_500_000L, "00");
        when(paymentRepository.findByProviderAndProviderTransIdForUpdate(ProviderEnum.VNPAY, txnRef))
                .thenReturn(Optional.empty());

        Map<String, String> res = paymentService.handleVnPayIpn(params);

        assertEquals("01", res.get("RspCode"));
    }

    @Test
    @DisplayName("IPN VNPay hợp lệ chuyển Payment -> SUCCESS, Booking -> CONFIRMED và trả mã 00")
    void handleVnPayIpn_validPayment_confirmsBookingAndReturns00() {
        String txnRef = "261208_valid123_101";
        Booking booking = buildSampleBooking(101L, 1L, 1_500_000.0, BookingStatusEnum.WAITING_FOR_PAYMENT);
        Payment payment = new Payment();
        payment.setPaymentId(500L);
        payment.setBooking(booking);
        payment.setProvider(ProviderEnum.VNPAY);
        payment.setProviderTransId(txnRef);
        payment.setAmount(1_500_000.0);
        payment.setStatus(PaymentStatusEnum.PENDING);

        when(paymentRepository.findByProviderAndProviderTransIdForUpdate(ProviderEnum.VNPAY, txnRef))
                .thenReturn(Optional.of(payment));

        Map<String, String> params = buildSignedIpnParams(txnRef, 1_500_000L, "00");
        Map<String, String> res = paymentService.handleVnPayIpn(params);

        assertEquals("00", res.get("RspCode"));
        assertEquals(PaymentStatusEnum.SUCCESS, payment.getStatus());
        assertEquals(BookingStatusEnum.CONFIRMED, booking.getStatus());
        verify(eventPublisher, times(1)).publishEvent(any(PaymentSucceededEvent.class));
    }

    @Test
    @DisplayName("IPN VNPay trùng lặp (Idempotent) trả mã 02 và không gửi trùng sự kiện")
    void handleVnPayIpn_duplicateIpn_returns02() {
        String txnRef = "261208_dup12345_101";
        Booking booking = buildSampleBooking(101L, 1L, 1_500_000.0, BookingStatusEnum.CONFIRMED);
        Payment payment = new Payment();
        payment.setPaymentId(501L);
        payment.setBooking(booking);
        payment.setProvider(ProviderEnum.VNPAY);
        payment.setProviderTransId(txnRef);
        payment.setAmount(1_500_000.0);
        payment.setStatus(PaymentStatusEnum.SUCCESS);

        when(paymentRepository.findByProviderAndProviderTransIdForUpdate(ProviderEnum.VNPAY, txnRef))
                .thenReturn(Optional.of(payment));

        Map<String, String> params = buildSignedIpnParams(txnRef, 1_500_000L, "00");
        Map<String, String> res = paymentService.handleVnPayIpn(params);

        assertEquals("02", res.get("RspCode"));
        verify(eventPublisher, never()).publishEvent(any());
    }

    @Test
    @DisplayName("IPN VNPay sai lệch số tiền chuyển Payment -> FAILED và trả mã 04")
    void handleVnPayIpn_amountMismatch_marksFailedAndReturns04() {
        String txnRef = "261208_amt12345_101";
        Booking booking = buildSampleBooking(101L, 1L, 1_500_000.0, BookingStatusEnum.WAITING_FOR_PAYMENT);
        Payment payment = new Payment();
        payment.setPaymentId(502L);
        payment.setBooking(booking);
        payment.setProvider(ProviderEnum.VNPAY);
        payment.setProviderTransId(txnRef);
        payment.setAmount(1_500_000.0);
        payment.setStatus(PaymentStatusEnum.PENDING);

        when(paymentRepository.findByProviderAndProviderTransIdForUpdate(ProviderEnum.VNPAY, txnRef))
                .thenReturn(Optional.of(payment));

        Map<String, String> params = buildSignedIpnParams(txnRef, 1_000_000L, "00");
        Map<String, String> res = paymentService.handleVnPayIpn(params);

        assertEquals("04", res.get("RspCode"));
        assertEquals(PaymentStatusEnum.FAILED, payment.getStatus());
        assertEquals(BookingStatusEnum.WAITING_FOR_PAYMENT, booking.getStatus());
    }

    @Test
    @DisplayName("Late Webhook VNPay trên đơn EXPIRED kích hoạt hoàn tiền 100% và không mở lại phòng")
    void handleVnPayIpn_lateWebhookOnExpiredBooking_createsFullRefundAndReturns00() {
        String txnRef = "261208_late1234_101";
        Booking booking = buildSampleBooking(101L, 1L, 1_500_000.0, BookingStatusEnum.EXPIRED);
        Payment payment = new Payment();
        payment.setPaymentId(503L);
        payment.setBooking(booking);
        payment.setProvider(ProviderEnum.VNPAY);
        payment.setProviderTransId(txnRef);
        payment.setAmount(1_500_000.0);
        payment.setStatus(PaymentStatusEnum.PENDING);

        when(paymentRepository.findByProviderAndProviderTransIdForUpdate(ProviderEnum.VNPAY, txnRef))
                .thenReturn(Optional.of(payment));

        Map<String, String> params = buildSignedIpnParams(txnRef, 1_500_000L, "00");
        Map<String, String> res = paymentService.handleVnPayIpn(params);

        assertEquals("00", res.get("RspCode"));
        assertEquals(PaymentStatusEnum.REFUND_PENDING, payment.getStatus());
        assertEquals(BookingStatusEnum.EXPIRED, booking.getStatus());
        verify(refundService, times(1)).createRefundRecord(
                eq(booking), eq(payment), eq(100),
                eq(new BigDecimal("1500000.00")), eq("LATE_PAYMENT_AFTER_EXPIRY"));
        verify(eventPublisher, times(1)).publishEvent(any(LatePaymentDetectedEvent.class));
    }

    @Test
    @DisplayName("Xác thực Return URL VNPay hợp lệ và giả mạo")
    void verifyVnPayReturn_validAndInvalidSignature() {
        String txnRef = "261208_ret12345_101";
        Booking booking = buildSampleBooking(101L, 1L, 1_500_000.0, BookingStatusEnum.WAITING_FOR_PAYMENT);
        Payment payment = new Payment();
        payment.setBooking(booking);
        payment.setProvider(ProviderEnum.VNPAY);
        payment.setProviderTransId(txnRef);

        when(paymentRepository.findByProviderAndProviderTransId(ProviderEnum.VNPAY, txnRef))
                .thenReturn(Optional.of(payment));

        Map<String, String> validParams = buildSignedIpnParams(txnRef, 1_500_000L, "00");
        Map<String, Object> validResult = paymentService.verifyVnPayReturn(validParams);
        assertTrue((Boolean) validResult.get("signatureValid"));
        assertTrue((Boolean) validResult.get("success"));
        assertEquals(101L, validResult.get("bookingId"));

        validParams.put("vnp_SecureHash", "tampered_signature");
        Map<String, Object> invalidResult = paymentService.verifyVnPayReturn(validParams);
        assertFalse((Boolean) invalidResult.get("signatureValid"));
        assertFalse((Boolean) invalidResult.get("success"));
    }
}
