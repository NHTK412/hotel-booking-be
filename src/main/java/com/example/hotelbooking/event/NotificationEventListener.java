package com.example.hotelbooking.event;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import com.example.hotelbooking.enums.NotificationTypeEnum;
import com.example.hotelbooking.model.Booking;
import com.example.hotelbooking.repository.BookingRepository;
import com.example.hotelbooking.service.NotificationService;

import lombok.RequiredArgsConstructor;

@Component
@RequiredArgsConstructor
public class NotificationEventListener {

    private static final Logger log = LoggerFactory.getLogger(NotificationEventListener.class);

    private final NotificationService notificationService;
    private final BookingRepository bookingRepository;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void onBookingCreated(BookingCreatedEvent event) {
        notificationService.createAndDispatch(
                event.userId(),
                NotificationTypeEnum.BOOKING_CREATED,
                "Đặt phòng thành công — Chờ thanh toán",
                "Đơn #" + event.bookingId() + " tại " + event.accommodationName()
                        + " (" + event.roomTypeName() + ") đang được giữ chỗ trong 15 phút.",
                "BOOKING",
                event.bookingId());
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void onPaymentSucceeded(PaymentSucceededEvent event) {
        Long userId = resolveBookingUserId(event.bookingId());
        if (userId == null) {
            return;
        }
        notificationService.createAndDispatch(
                userId,
                NotificationTypeEnum.BOOKING_CONFIRMED,
                "Thanh toán thành công — Đơn đã được xác nhận",
                "Đơn #" + event.bookingId() + " tại " + event.hotelName()
                        + " đã thanh toán thành công (" + event.amount() + " VND).",
                "BOOKING",
                event.bookingId());
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void onBookingExpired(BookingExpiredEvent event) {
        notificationService.createAndDispatch(
                event.userId(),
                NotificationTypeEnum.BOOKING_EXPIRED,
                "Đơn đặt phòng đã hết hạn giữ chỗ",
                "Đơn #" + event.bookingId() + " tại " + event.accommodationName()
                        + " đã tự động hủy do quá thời gian thanh toán 15 phút.",
                "BOOKING",
                event.bookingId());
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void onBookingCanceled(BookingCanceledEvent event) {
        Long userId = event.userId() != null ? event.userId() : resolveBookingUserId(event.bookingId());
        if (userId == null) {
            return;
        }
        String actor = event.canceledByHost() ? "Cơ sở lưu trú" : "Bạn";
        notificationService.createAndDispatch(
                userId,
                NotificationTypeEnum.BOOKING_CANCELED,
                "Đơn đặt phòng #" + event.bookingId() + " đã được hủy",
                actor + " đã hủy đơn #" + event.bookingId()
                        + ". Mức hoàn tiền áp dụng: " + event.refundPercent() + "% (" + event.refundAmount() + " VND).",
                "BOOKING",
                event.bookingId());
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void onRefundRequested(RefundRequestedEvent event) {
        Long userId = resolveBookingUserId(event.bookingId());
        if (userId == null) {
            return;
        }
        notificationService.createAndDispatch(
                userId,
                NotificationTypeEnum.REFUND_REQUESTED,
                "Yêu cầu hoàn tiền đã được ghi nhận",
                "Yêu cầu hoàn tiền #" + event.refundId() + " cho đơn #" + event.bookingId()
                        + " với số tiền " + event.amount() + " VND đang chờ Admin duyệt.",
                "REFUND",
                event.refundId());
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void onRefundCompleted(RefundCompletedEvent event) {
        Long userId = resolveBookingUserId(event.bookingId());
        if (userId == null) {
            return;
        }
        notificationService.createAndDispatch(
                userId,
                NotificationTypeEnum.REFUND_COMPLETED,
                "Hoàn tiền thành công",
                "Khoản hoàn tiền #" + event.refundId() + " (" + event.amount()
                        + " VND) cho đơn #" + event.bookingId() + " đã được xử lý hoàn tất.",
                "REFUND",
                event.refundId());
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void onLatePaymentDetected(LatePaymentDetectedEvent event) {
        Long userId = resolveBookingUserId(event.bookingId());
        if (userId == null) {
            return;
        }
        notificationService.createAndDispatch(
                userId,
                NotificationTypeEnum.LATE_PAYMENT_ALERT,
                "Cảnh báo thanh toán trễ — Đã tự động tạo hoàn tiền 100%",
                "Hệ thống nhận thanh toán trễ cho đơn #" + event.bookingId()
                        + " đã hết hạn (" + event.amount() + " VND) và đã tự động chuyển sang hoàn tiền 100%.",
                "PAYMENT",
                event.paymentId());
    }

    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onNotificationDispatched(NotificationDispatchedEvent event) {
        try {
            notificationService.dispatchFcmWithRetry(event.userId(), event.title(), event.body());
        } catch (Exception ex) {
            log.error("Lỗi khi gửi FCM async cho notificationId={}: {}", event.notificationId(), ex.getMessage());
        }
    }

    private Long resolveBookingUserId(Long bookingId) {
        if (bookingId == null) {
            return null;
        }
        return bookingRepository.findById(bookingId)
                .map(Booking::getUser)
                .map(u -> u.getId())
                .orElse(null);
    }
}
