package com.example.hotelbooking.event;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import com.example.hotelbooking.service.MailService;
import com.example.hotelbooking.service.NotificationService;

import lombok.RequiredArgsConstructor;

@Component
@RequiredArgsConstructor
public class PaymentNotificationListener {

    private static final Logger log = LoggerFactory.getLogger(PaymentNotificationListener.class);
    private final MailService mailService;

    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onPaymentSucceeded(PaymentSucceededEvent event) {
        if (event.customerEmail() == null || event.customerEmail().isBlank()) {
            return;
        }
        String emailBody = "Xin cảm ơn bạn đã đặt phòng tại khách sạn của chúng tôi.\n"
                + "Đơn hàng của bạn đã được tạo thành công và đã thanh toán qua ZaloPay.\n\n"
                + "Chi tiết đơn hàng:\n"
                + "Mã giao dịch: " + event.appTransId() + "\n"
                + "Số tiền: " + event.amount() + " VNĐ\n"
                + "Mô tả: Thanh toán hóa đơn\n\n"
                + "Khách sạn: " + event.hotelName() + "\n"
                + "Địa chỉ: " + event.hotelAddress() + "\n"
                + "Loại phòng: " + event.roomTypeName() + "\n"
                + "Phòng: " + event.roomNumber() + "\n"
                + "Bạn có thể xem chi tiết đơn hàng trên app.\n"
                + "Trân trọng,\n"
                + "Khách sạn của chúng tôi.";
        int attempt = 0;
        while (attempt < NotificationService.NOTIFICATION_RETRY_LIMIT) {
            attempt++;
            try {
                mailService.sendEmail(event.customerEmail(), "Thông báo đơn hàng ZaloPay", emailBody);
                return;
            } catch (Exception ex) {
                log.warn("[PaymentSucceededEvent] Gửi email thất bại lần {}/{} cho booking {} (traceId={}): {}",
                        attempt, NotificationService.NOTIFICATION_RETRY_LIMIT,
                        event.bookingId(), MDC.get("traceId"), ex.getMessage());
            }
        }
        log.error("[PaymentSucceededEvent] Đã hết {} lần thử gửi email xác nhận cho booking {} (traceId={}).",
                NotificationService.NOTIFICATION_RETRY_LIMIT, event.bookingId(), MDC.get("traceId"));
    }
}
