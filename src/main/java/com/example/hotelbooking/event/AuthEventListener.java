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
public class AuthEventListener {

    private static final Logger log = LoggerFactory.getLogger(AuthEventListener.class);
    private final MailService mailService;

    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onOtpRequested(OtpRequestedEvent event) {
        if (event.email() == null || event.email().isBlank()) {
            return;
        }
        boolean isRegister = "REGISTER".equalsIgnoreCase(event.purpose());
        String subject = isRegister
                ? "Mã xác thực đăng ký tài khoản — VnTravel"
                : "Mã xác thực khôi phục mật khẩu — VnTravel";
        String html = isRegister
                ? EmailTemplateBuilder.buildRegisterOtpHtml(event.otpCode(), 5)
                : EmailTemplateBuilder.buildResetPasswordOtpHtml(event.otpCode(), 5);
        sendWithRetry(event.email(), subject, html, "OtpRequestedEvent");
    }

    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onPasswordResetCompleted(PasswordResetCompletedEvent event) {
        if (event.email() == null || event.email().isBlank()) {
            return;
        }
        sendWithRetry(
                event.email(),
                "Thông báo đổi mật khẩu thành công — VnTravel",
                EmailTemplateBuilder.buildPasswordResetSuccessHtml(),
                "PasswordResetCompletedEvent");
    }

    private void sendWithRetry(String to, String subject, String body, String eventName) {
        int attempt = 0;
        while (attempt < NotificationService.NOTIFICATION_RETRY_LIMIT) {
            attempt++;
            try {
                mailService.sendEmail(to, subject, body);
                return;
            } catch (Exception ex) {
                log.warn("[{}] Gửi email thất bại lần {}/{} (traceId={}): {}",
                        eventName, attempt, NotificationService.NOTIFICATION_RETRY_LIMIT,
                        MDC.get("traceId"), ex.getMessage());
            }
        }
        log.error("[{}] Đã hết {} lần thử gửi email (traceId={}).",
                eventName, NotificationService.NOTIFICATION_RETRY_LIMIT, MDC.get("traceId"));
    }
}
