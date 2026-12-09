package com.example.hotelbooking.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.SimpleDateFormat;
import java.time.LocalDateTime;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.json.JSONObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.hotelbooking.dto.zalopay.CreateOrderRequest;
import com.example.hotelbooking.dto.zalopay.ZaloPayResponseDTO;
import com.example.hotelbooking.enums.BookingSourceEnum;
import com.example.hotelbooking.enums.BookingStatusEnum;
import com.example.hotelbooking.enums.PaymentStatusEnum;
import com.example.hotelbooking.enums.ProviderEnum;
import com.example.hotelbooking.event.LatePaymentDetectedEvent;
import com.example.hotelbooking.event.PaymentSucceededEvent;
import com.example.hotelbooking.exception.AccessDeniedException;
import com.example.hotelbooking.exception.ConflictException;
import com.example.hotelbooking.exception.NotFoundException;
import com.example.hotelbooking.model.Booking;
import com.example.hotelbooking.model.Payment;
import com.example.hotelbooking.payment.PaymentGatewayAdapter;
import com.example.hotelbooking.payment.PaymentGatewayAdapter.CreateOrderCommand;
import com.example.hotelbooking.payment.PaymentGatewayFactory;
import com.example.hotelbooking.payment.VnPayGatewayAdapter;
import com.example.hotelbooking.repository.BookingRepository;
import com.example.hotelbooking.repository.PaymentRepository;
import com.example.hotelbooking.statemachine.BookingStateMachine;
import com.example.hotelbooking.statemachine.PaymentStateMachine;
import com.example.hotelbooking.util.BookingPolicyConstants;

import lombok.RequiredArgsConstructor;

/**
 * Service xử lý thanh toán theo Strategy Pattern, Idempotency và bảo vệ Late Webhook.
 */
@Service
@RequiredArgsConstructor
public class ZaloPayService {

    private static final Logger log = LoggerFactory.getLogger(ZaloPayService.class);
    public static final int PAYMENT_IDEMPOTENCY_WINDOW_MINUTES = 60;

    private final BookingRepository bookingRepository;
    private final PaymentRepository paymentRepository;
    private final PaymentGatewayFactory paymentGatewayFactory;
    private final RefundService refundService;
    private final ApplicationEventPublisher eventPublisher;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private WalletService walletService;

    private String getAppTransId(Long bookingId) {
        String date = new SimpleDateFormat("yyMMdd").format(new Date());
        String shortUuid = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        return date + "_" + shortUuid + "_" + bookingId;
    }

    @Transactional
    public ZaloPayResponseDTO createOrder(Long currentUserId, String appUser, CreateOrderRequest req) {
        return createOrder(currentUserId, appUser, req, "127.0.0.1");
    }

    @Transactional
    public ZaloPayResponseDTO createOrder(Long currentUserId, String appUser, CreateOrderRequest req, String clientIp) {

        Booking b = bookingRepository.findById(req.getBookingId())
                .orElseThrow(() -> new NotFoundException("Booking not found"));

        if (b.getUser() == null || currentUserId == null || !b.getUser().getId().equals(currentUserId)) {
            throw new AccessDeniedException("Bạn không có quyền tạo giao dịch thanh toán cho đơn đặt phòng của người khác.");
        }

        if (b.getStatus() != BookingStatusEnum.WAITING_FOR_PAYMENT) {
            throw new ConflictException("INVALID_STATE_TRANSITION",
                    "Chỉ những đơn đặt phòng đang chờ thanh toán (WAITING_FOR_PAYMENT) mới có thể tạo giao dịch.");
        }

        LocalDateTime now = LocalDateTime.now(BookingPolicyConstants.SYSTEM_ZONE_ID);
        if (b.getExpiredAt() != null && now.isAfter(b.getExpiredAt())) {
            BookingStateMachine.validateTransition(b.getStatus(), BookingStatusEnum.EXPIRED);
            b.setStatus(BookingStatusEnum.EXPIRED);
            bookingRepository.save(b);
            throw new ConflictException("BOOKING_EXPIRED", "Đơn đặt phòng đã hết thời gian giữ chỗ thanh toán.");
        }

        ProviderEnum provider = req.getProvider() != null ? req.getProvider() : ProviderEnum.VNPAY;

        if (req.getIdempotencyKey() != null && !req.getIdempotencyKey().isBlank()) {
            LocalDateTime windowStart = now.minusMinutes(PAYMENT_IDEMPOTENCY_WINDOW_MINUTES);
            Optional<Payment> existingPayment = paymentRepository
                    .findFirstByBooking_BookingIdAndIdempotencyKeyAndCreateAtAfterOrderByCreateAtDesc(
                            b.getBookingId(), req.getIdempotencyKey().trim(), windowStart);
            if (existingPayment.isPresent() && existingPayment.get().getOrderUrl() != null) {
                Payment existing = existingPayment.get();
                return ZaloPayResponseDTO.builder()
                        .returnCode(1)
                        .returnMessage("Idempotent order returned")
                        .orderUrl(existing.getOrderUrl())
                        .paymentUrl(existing.getOrderUrl())
                        .orderToken(existing.getProviderTransId())
                        .provider(existing.getProvider().name())
                        .build();
            }
        }

        String appTransId = getAppTransId(req.getBookingId());

        // Thanh toán trực tiếp bằng Ví nội bộ Khách hàng (trừ số dư khả dụng & xác nhận đơn tức thì)
        if (provider == ProviderEnum.WALLET) {
            if (walletService == null) {
                throw new ConflictException("WALLET_UNAVAILABLE", "Hệ thống ví nội bộ hiện chưa sẵn sàng.");
            }
            BigDecimal bookingAmount = BigDecimal.valueOf(b.getFinalPrice()).setScale(2, RoundingMode.HALF_UP);
            walletService.debitCustomerWalletForBooking(currentUserId, b, bookingAmount);

            Payment walletPayment = new Payment();
            walletPayment.setBooking(b);
            walletPayment.setProvider(ProviderEnum.WALLET);
            walletPayment.setAmount(b.getFinalPrice());
            walletPayment.setStatus(PaymentStatusEnum.SUCCESS);
            walletPayment.setProviderTransId("WALLET_" + appTransId);
            walletPayment.setIdempotencyKey(req.getIdempotencyKey() != null ? req.getIdempotencyKey().trim() : null);
            paymentRepository.save(walletPayment);

            BookingStateMachine.validateTransition(b.getStatus(), BookingStatusEnum.CONFIRMED);
            b.setStatus(BookingStatusEnum.CONFIRMED);
            bookingRepository.save(b);

            walletService.holdEscrowForOnlineBooking(b, bookingAmount);

            eventPublisher.publishEvent(new PaymentSucceededEvent(
                    b.getBookingId(),
                    walletPayment.getPaymentId(),
                    walletPayment.getProviderTransId(),
                    b.getCustomerEmail(),
                    b.getCustomerName(),
                    b.getRoom().getRoomType().getAccommodation().getAccommodationName(),
                    b.getRoom().getRoomType().getAccommodation().getAddress(),
                    b.getRoom().getRoomType().getName(),
                    b.getRoom().getName(),
                    b.getFinalPrice()));

            return ZaloPayResponseDTO.builder()
                    .returnCode(1)
                    .returnMessage("Thanh toán bằng ví nội bộ thành công")
                    .orderToken(walletPayment.getProviderTransId())
                    .provider(ProviderEnum.WALLET.name())
                    .build();
        }

        PaymentGatewayAdapter adapter = paymentGatewayFactory.getAdapter(provider);

        long amountVnd = BigDecimal.valueOf(b.getFinalPrice()).setScale(0, RoundingMode.HALF_UP).longValue();
        ZaloPayResponseDTO gatewayResponse = adapter.createOrder(new CreateOrderCommand(
                b.getBookingId(),
                appTransId,
                appUser,
                amountVnd,
                req.getDescription(),
                clientIp));
        if (gatewayResponse.getPaymentUrl() == null) {
            gatewayResponse.setPaymentUrl(gatewayResponse.getOrderUrl());
        }
        if (gatewayResponse.getProvider() == null) {
            gatewayResponse.setProvider(provider.name());
        }

        Payment p = new Payment();
        p.setBooking(b);
        p.setProvider(provider);
        p.setAmount(b.getFinalPrice());
        p.setStatus(PaymentStatusEnum.PENDING);
        p.setProviderTransId(appTransId);
        p.setIdempotencyKey(req.getIdempotencyKey() != null ? req.getIdempotencyKey().trim() : null);
        p.setOrderUrl(gatewayResponse.getOrderUrl());
        paymentRepository.save(p);

        return gatewayResponse;
    }

    /**
     * Tiếp nhận và xử lý IPN từ VNPay theo chuẩn 2.1.0:
     * - 97: Sai chữ ký HMAC-SHA512
     * - 01: Không tìm thấy giao dịch
     * - 02: Giao dịch đã được xác nhận trước đó (Idempotent)
     * - 04: Sai lệch số tiền (vnp_Amount != finalPrice * 100)
     * - 00: Xác nhận thành công (bao gồm cả xử lý Late Webhook hoàn tiền 100% hoặc ghi nhận thất bại từ ngân hàng)
     */
    @Transactional
    public Map<String, String> handleVnPayIpn(Map<String, String> params) {
        VnPayGatewayAdapter vnPayAdapter = (VnPayGatewayAdapter) paymentGatewayFactory.getAdapter(ProviderEnum.VNPAY);
        if (!vnPayAdapter.verifySignature(params)) {
            log.warn("[SECURITY] Từ chối IPN VNPay do chữ ký HMAC-SHA512 không hợp lệ.");
            return vnpayResponse("97", "Invalid Checksum");
        }

        String txnRef = params.get("vnp_TxnRef");
        if (txnRef == null || txnRef.isBlank()) {
            return vnpayResponse("01", "Order not Found");
        }

        Optional<Payment> paymentOpt = paymentRepository
                .findByProviderAndProviderTransIdForUpdate(ProviderEnum.VNPAY, txnRef);
        if (paymentOpt.isEmpty()) {
            return vnpayResponse("01", "Order not Found");
        }
        Payment payment = paymentOpt.get();

        // 1. Idempotency: giao dịch đã xử lý xong -> trả 02 theo đặc tả VNPay IPN
        if (payment.getStatus() == PaymentStatusEnum.SUCCESS
                || payment.getStatus() == PaymentStatusEnum.REFUND_PENDING
                || payment.getStatus() == PaymentStatusEnum.REFUNDED) {
            return vnpayResponse("02", "Order already confirmed");
        }

        Booking booking = payment.getBooking();
        if (booking == null) {
            return vnpayResponse("01", "Order not Found");
        }

        // 2. Đối chiếu tuyệt đối số tiền: vnp_Amount = amountVnd * 100
        long vnpAmountRaw;
        try {
            vnpAmountRaw = Long.parseLong(params.getOrDefault("vnp_Amount", "-1"));
        } catch (NumberFormatException ex) {
            return vnpayResponse("04", "Invalid Amount");
        }

        long expectedVnpAmount = BigDecimal.valueOf(booking.getFinalPrice())
                .setScale(0, RoundingMode.HALF_UP)
                .longValue() * 100L;
        if (vnpAmountRaw != expectedVnpAmount) {
            log.warn("[SECURITY] Sai lệch số tiền IPN VNPay booking {}: expected={}, received={}",
                    booking.getBookingId(), expectedVnpAmount, vnpAmountRaw);
            PaymentStateMachine.validateTransition(payment.getStatus(), PaymentStatusEnum.FAILED);
            payment.setStatus(PaymentStatusEnum.FAILED);
            payment.setRawCallbackData(new JSONObject(params).toString());
            paymentRepository.save(payment);
            return vnpayResponse("04", "Invalid Amount");
        }

        payment.setRawCallbackData(new JSONObject(params).toString());

        // 3. Nếu khách hủy hoặc giao dịch thất bại trên cổng VNPay -> đánh dấu FAILED
        String responseCode = params.getOrDefault("vnp_ResponseCode", "");
        String transactionStatus = params.getOrDefault("vnp_TransactionStatus", responseCode);
        if (!"00".equals(responseCode) || !"00".equals(transactionStatus)) {
            if (payment.getStatus() == PaymentStatusEnum.PENDING) {
                PaymentStateMachine.validateTransition(payment.getStatus(), PaymentStatusEnum.FAILED);
                payment.setStatus(PaymentStatusEnum.FAILED);
                paymentRepository.save(payment);
            }
            return vnpayResponse("00", "Confirm Success");
        }

        BigDecimal receivedAmount = BigDecimal.valueOf(vnpAmountRaw)
                .divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);

        // 4. Bảo vệ Late Webhook: Booking đã EXPIRED hoặc CANCELED -> KHÔNG mở lại phòng, hoàn 100%
        if (booking.getStatus() == BookingStatusEnum.EXPIRED || booking.getStatus() == BookingStatusEnum.CANCELED) {
            log.warn("[LATE_WEBHOOK] Nhận IPN VNPay trễ cho booking {} đang ở trạng thái {}. Chuyển hoàn tiền 100%.",
                    booking.getBookingId(), booking.getStatus());
            PaymentStateMachine.validateTransition(payment.getStatus(), PaymentStatusEnum.REFUND_PENDING);
            payment.setStatus(PaymentStatusEnum.REFUND_PENDING);
            paymentRepository.save(payment);

            refundService.createRefundRecord(
                    booking, payment, 100, receivedAmount, "LATE_PAYMENT_AFTER_EXPIRY");
            eventPublisher.publishEvent(new LatePaymentDetectedEvent(
                    booking.getBookingId(), payment.getPaymentId(), txnRef, receivedAmount));

            return vnpayResponse("00", "Confirm Success");
        }

        // 5. Luồng thanh toán hợp lệ
        PaymentStateMachine.validateTransition(payment.getStatus(), PaymentStatusEnum.SUCCESS);
        payment.setStatus(PaymentStatusEnum.SUCCESS);
        paymentRepository.save(payment);

        BookingStateMachine.validateTransition(booking.getStatus(), BookingStatusEnum.CONFIRMED);
        booking.setStatus(BookingStatusEnum.CONFIRMED);
        bookingRepository.save(booking);

        if (walletService != null) {
            if (booking.getBookingSource() == BookingSourceEnum.WALK_IN) {
                walletService.creditWalkInVnPayToAccommodationWallet(booking, receivedAmount);
            } else {
                walletService.holdEscrowForOnlineBooking(booking, receivedAmount);
            }
        }

        eventPublisher.publishEvent(new PaymentSucceededEvent(
                booking.getBookingId(),
                payment.getPaymentId(),
                txnRef,
                booking.getCustomerEmail(),
                booking.getCustomerName(),
                booking.getRoom().getRoomType().getAccommodation().getAccommodationName(),
                booking.getRoom().getRoomType().getAccommodation().getAddress(),
                booking.getRoom().getRoomType().getName(),
                booking.getRoom().getName(),
                booking.getFinalPrice()));

        return vnpayResponse("00", "Confirm Success");
    }

    /**
     * Xác thực chữ ký Return URL VNPay cho trình duyệt/WebView (chỉ đọc, không cập nhật trạng thái đơn).
     */
    @Transactional(readOnly = true)
    public Map<String, Object> verifyVnPayReturn(Map<String, String> params) {
        VnPayGatewayAdapter vnPayAdapter = (VnPayGatewayAdapter) paymentGatewayFactory.getAdapter(ProviderEnum.VNPAY);
        boolean signatureValid = vnPayAdapter.verifySignature(params);
        String responseCode = params.getOrDefault("vnp_ResponseCode", "");
        String txnRef = params.getOrDefault("vnp_TxnRef", "");

        Long bookingId = null;
        if (!txnRef.isBlank()) {
            bookingId = paymentRepository.findByProviderAndProviderTransId(ProviderEnum.VNPAY, txnRef)
                    .map(p -> p.getBooking() != null ? p.getBooking().getBookingId() : null)
                    .orElse(null);
        }

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("signatureValid", signatureValid);
        data.put("success", signatureValid && "00".equals(responseCode));
        data.put("responseCode", responseCode);
        data.put("txnRef", txnRef);
        data.put("bookingId", bookingId);
        return data;
    }

    private Map<String, String> vnpayResponse(String rspCode, String message) {
        Map<String, String> body = new LinkedHashMap<>();
        body.put("RspCode", rspCode);
        body.put("Message", message);
        return body;
    }

    @Transactional
    public JSONObject handleCallback(String dataStr, String reqMac) {
        JSONObject result = new JSONObject();

        PaymentGatewayAdapter adapter = paymentGatewayFactory.getAdapter(ProviderEnum.ZALOPAY);
        if (!adapter.verifyCallbackMac(dataStr, reqMac)) {
            log.warn("[SECURITY] Từ chối Webhook ZaloPay do chữ ký MAC không hợp lệ.");
            result.put("return_code", -1);
            result.put("return_message", "mac not equal");
            return result;
        }

        JSONObject data = new JSONObject(dataStr);
        String appTransId = data.getString("app_trans_id");
        long callbackAmount = data.getLong("amount");
        long bookingId = Long.parseLong(appTransId.split("_")[2]);

        Payment payment = paymentRepository.findByProviderAndProviderTransIdForUpdate(ProviderEnum.ZALOPAY, appTransId)
                .orElseThrow(() -> new NotFoundException("Payment not found: " + appTransId));

        // 1. Idempotency: Duplicate IPN đã xử lý xong -> trả success ngay, không gửi trùng email
        if (payment.getStatus() == PaymentStatusEnum.SUCCESS
                || payment.getStatus() == PaymentStatusEnum.REFUND_PENDING
                || payment.getStatus() == PaymentStatusEnum.REFUNDED) {
            result.put("return_code", 1);
            result.put("return_message", "success");
            return result;
        }

        Booking booking = bookingRepository.findById(bookingId)
                .orElseThrow(() -> new NotFoundException("Booking not found: " + bookingId));

        // 2. Đối chiếu tuyệt đối số tiền callback == booking.finalPrice
        BigDecimal expectedAmount = BigDecimal.valueOf(booking.getFinalPrice()).setScale(2, RoundingMode.HALF_UP);
        BigDecimal receivedAmount = BigDecimal.valueOf(callbackAmount).setScale(2, RoundingMode.HALF_UP);
        if (expectedAmount.compareTo(receivedAmount) != 0) {
            log.warn("[SECURITY] Sai lệch số tiền Webhook booking {}: expected={}, received={}",
                    bookingId, expectedAmount, receivedAmount);
            PaymentStateMachine.validateTransition(payment.getStatus(), PaymentStatusEnum.FAILED);
            payment.setStatus(PaymentStatusEnum.FAILED);
            payment.setRawCallbackData(dataStr);
            paymentRepository.save(payment);
            result.put("return_code", -1);
            result.put("return_message", "amount mismatch");
            return result;
        }

        payment.setRawCallbackData(dataStr);

        // 3. Bảo vệ Late Webhook: Booking đã EXPIRED hoặc CANCELED -> KHÔNG mở lại phòng, hoàn tiền 100%
        if (booking.getStatus() == BookingStatusEnum.EXPIRED || booking.getStatus() == BookingStatusEnum.CANCELED) {
            log.warn("[LATE_WEBHOOK] Nhận thanh toán trễ cho booking {} đang ở trạng thái {}. Chuyển sang hoàn tiền 100%.",
                    bookingId, booking.getStatus());
            PaymentStateMachine.validateTransition(payment.getStatus(), PaymentStatusEnum.REFUND_PENDING);
            payment.setStatus(PaymentStatusEnum.REFUND_PENDING);
            paymentRepository.save(payment);

            refundService.createRefundRecord(
                    booking, payment, 100, receivedAmount, "LATE_PAYMENT_AFTER_EXPIRY");
            eventPublisher.publishEvent(new LatePaymentDetectedEvent(
                    booking.getBookingId(), payment.getPaymentId(), appTransId, receivedAmount));

            result.put("return_code", 1);
            result.put("return_message", "success");
            return result;
        }

        // 4. Luồng thanh toán hợp lệ
        PaymentStateMachine.validateTransition(payment.getStatus(), PaymentStatusEnum.SUCCESS);
        payment.setStatus(PaymentStatusEnum.SUCCESS);
        paymentRepository.save(payment);

        BookingStateMachine.validateTransition(booking.getStatus(), BookingStatusEnum.CONFIRMED);
        booking.setStatus(BookingStatusEnum.CONFIRMED);
        bookingRepository.save(booking);

        eventPublisher.publishEvent(new PaymentSucceededEvent(
                booking.getBookingId(),
                payment.getPaymentId(),
                appTransId,
                booking.getCustomerEmail(),
                booking.getCustomerName(),
                booking.getRoom().getRoomType().getAccommodation().getAccommodationName(),
                booking.getRoom().getRoomType().getAccommodation().getAddress(),
                booking.getRoom().getRoomType().getName(),
                booking.getRoom().getName(),
                booking.getFinalPrice()));

        result.put("return_code", 1);
        result.put("return_message", "success");
        return result;
    }
}
