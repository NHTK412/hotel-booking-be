package com.example.hotelbooking.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.SimpleDateFormat;
import java.time.LocalDateTime;
import java.util.Date;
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

    private String getAppTransId(Long bookingId) {
        String date = new SimpleDateFormat("yyMMdd").format(new Date());
        String shortUuid = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        return date + "_" + shortUuid + "_" + bookingId;
    }

    @Transactional
    public ZaloPayResponseDTO createOrder(Long currentUserId, String appUser, CreateOrderRequest req) {

        Booking b = bookingRepository.findById(req.getBookingId())
                .orElseThrow(() -> new NotFoundException("Booking not found"));

        if (b.getUser() == null || currentUserId == null || !b.getUser().getId().equals(currentUserId)) {
            throw new AccessDeniedException("Bạn không có quyền tạo giao dịch thanh toán cho đơn đặt phòng của người khác.");
        }

        if (b.getStatus() != BookingStatusEnum.WAITING_FOR_PAYMENT) {
            throw new ConflictException("INVALID_STATE_TRANSITION",
                    "Only bookings with status WAITING_FOR_PAYMENT can be paid via ZaloPay");
        }

        LocalDateTime now = LocalDateTime.now(BookingPolicyConstants.SYSTEM_ZONE_ID);
        if (b.getExpiredAt() != null && now.isAfter(b.getExpiredAt())) {
            BookingStateMachine.validateTransition(b.getStatus(), BookingStatusEnum.EXPIRED);
            b.setStatus(BookingStatusEnum.EXPIRED);
            bookingRepository.save(b);
            throw new ConflictException("BOOKING_EXPIRED", "Đơn đặt phòng đã hết thời gian giữ chỗ thanh toán.");
        }

        ProviderEnum provider = req.getProvider() != null ? req.getProvider() : ProviderEnum.ZALOPAY;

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
                        .orderToken(existing.getProviderTransId())
                        .build();
            }
        }

        String appTransId = getAppTransId(req.getBookingId());
        PaymentGatewayAdapter adapter = paymentGatewayFactory.getAdapter(provider);

        long amountVnd = BigDecimal.valueOf(b.getFinalPrice()).setScale(0, RoundingMode.HALF_UP).longValue();
        ZaloPayResponseDTO gatewayResponse = adapter.createOrder(new CreateOrderCommand(
                b.getBookingId(),
                appTransId,
                appUser,
                amountVnd,
                req.getDescription()));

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
