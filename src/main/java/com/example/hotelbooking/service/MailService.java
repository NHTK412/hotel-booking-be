package com.example.hotelbooking.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;

import com.example.hotelbooking.util.EmailTemplateBuilder;

import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;

/**
 * Dịch vụ gửi Email HTML chuẩn UTF-8 kèm tên thương hiệu VnTravel qua JavaMailSender.
 */
@Service
public class MailService {

    private static final Logger log = LoggerFactory.getLogger(MailService.class);

    private final JavaMailSender mailSender;

    @Value("${spring.mail.username:}")
    private String fromAddress;

    @Value("${mail.from.name:VnTravel}")
    private String fromName;

    public MailService(JavaMailSender mailSender) {
        this.mailSender = mailSender;
    }

    /**
     * Gửi email ở định dạng HTML (tự bọc layout HTML nếu nội dung truyền vào là văn bản thuần).
     *
     * @param to      địa chỉ email người nhận
     * @param subject tiêu đề email
     * @param body    nội dung HTML hoặc văn bản thuần
     */
    public void sendEmail(String to, String subject, String body) {
        String htmlContent = isHtmlContent(body)
                ? body
                : EmailTemplateBuilder.buildGenericNotificationHtml(subject, body);
        sendHtmlEmail(to, subject, htmlContent);
    }

    /**
     * Gửi email HTML thuần UTF-8 với tiêu đề người gửi hiển thị tên thương hiệu.
     *
     * @param to          địa chỉ email người nhận
     * @param subject     tiêu đề email
     * @param htmlContent nội dung HTML đầy đủ
     */
    public void sendHtmlEmail(String to, String subject, String htmlContent) {
        try {
            MimeMessage mimeMessage = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(mimeMessage, true, "UTF-8");

            if (fromAddress != null && !fromAddress.isBlank()) {
                String displayName = (fromName != null && !fromName.isBlank()) ? fromName : "VnTravel";
                helper.setFrom(new InternetAddress(fromAddress.trim(), displayName, "UTF-8"));
            }
            helper.setTo(to);
            helper.setSubject(subject);
            helper.setText(htmlContent, true);

            mailSender.send(mimeMessage);
        } catch (Exception e) {
            log.error("Lỗi khi gửi email HTML tới {}: {}", to, e.getMessage());
        }
    }

    private boolean isHtmlContent(String body) {
        if (body == null) {
            return false;
        }
        String trimmed = body.trim().toLowerCase();
        return trimmed.startsWith("<!doctype html") || trimmed.startsWith("<html");
    }
}
