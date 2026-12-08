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
import com.example.hotelbooking.util.EmailTemplateBuilder;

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
        String formattedAmount = event.amount() != null
                ? String.format("%,.0f", event.amount().doubleValue()).replace(',', '.')
                : "0";
        String emailHtml = EmailTemplateBuilder.buildBookingPaymentSuccessHtml(
                event.appTransId(),
                formattedAmount,
                event.hotelName(),
                event.hotelAddress(),
                event.roomTypeName(),
                event.roomNumber());
        int attempt = 0;
        while (attempt < NotificationService.NOTIFICATION_RETRY_LIMIT) {
            attempt++;
            try {
                mailService.sendEmail(event.customerEmail(), "Xác nhận đặt phòng thành công — VnTravel", emailHtml);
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
