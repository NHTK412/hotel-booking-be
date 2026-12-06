package com.example.hotelbooking.service;

import java.time.LocalDateTime;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.hotelbooking.dto.common.PagedResponse;
import com.example.hotelbooking.dto.notification.NotificationResponseDTO;
import com.example.hotelbooking.enums.NotificationTypeEnum;
import com.example.hotelbooking.event.NotificationDispatchedEvent;
import com.example.hotelbooking.exception.AccessDeniedException;
import com.example.hotelbooking.exception.NotFoundException;
import com.example.hotelbooking.model.Device;
import com.example.hotelbooking.model.Notification;
import com.example.hotelbooking.model.User;
import com.example.hotelbooking.repository.DeviceRepository;
import com.example.hotelbooking.repository.NotificationRepository;
import com.example.hotelbooking.repository.UserAuthProviderRepository;
import com.example.hotelbooking.repository.UserRepository;
import com.example.hotelbooking.util.BookingPolicyConstants;
import com.example.hotelbooking.util.PaginationUtil;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class NotificationService {

    private static final Logger log = LoggerFactory.getLogger(NotificationService.class);

    public static final boolean FEATURE_FCM_PUSH_ENABLED = true;
    public static final int NOTIFICATION_RETRY_LIMIT = 3;

    private final NotificationRepository notificationRepository;
    private final UserRepository userRepository;
    private final UserAuthProviderRepository userAuthProviderRepository;
    private final DeviceRepository deviceRepository;
    private final FcmService fcmService;
    private final ApplicationEventPublisher eventPublisher;

    @Transactional
    public NotificationResponseDTO createAndDispatch(
            Long userId,
            NotificationTypeEnum type,
            String title,
            String body,
            String referenceType,
            Long referenceId) {
        if (userId == null) {
            return null;
        }
        User user = userRepository.findById(userId).orElse(null);
        if (user == null) {
            log.warn("Bỏ qua lưu thông báo do không tìm thấy userId={}", userId);
            return null;
        }

        Notification notification = Notification.builder()
                .user(user)
                .type(type)
                .title(title)
                .body(body)
                .referenceType(referenceType)
                .referenceId(referenceId)
                .isRead(false)
                .build();

        Notification saved = notificationRepository.save(notification);

        eventPublisher.publishEvent(new NotificationDispatchedEvent(
                saved.getNotificationId(),
                userId,
                saved.getType(),
                saved.getTitle(),
                saved.getBody()));

        return toDto(saved);
    }

    public void dispatchFcmWithRetry(Long userId, String title, String body) {
        if (!FEATURE_FCM_PUSH_ENABLED || userId == null) {
            return;
        }
        List<Device> devices = deviceRepository.findByUser_Id(userId);
        if (devices == null || devices.isEmpty()) {
            return;
        }

        for (Device device : devices) {
            String token = device.getFcmToken();
            if (token == null || token.isBlank()) {
                continue;
            }
            sendToTokenWithRetry(userId, title, body, token);
        }
    }

    private void sendToTokenWithRetry(Long userId, String title, String body, String token) {
        int attempt = 0;
        while (attempt < NOTIFICATION_RETRY_LIMIT) {
            attempt++;
            try {
                fcmService.sendNotification(title, body, token);
                return;
            } catch (Exception ex) {
                log.warn("Gửi FCM thất bại (lần {}/{}) cho userId={}: {}",
                        attempt, NOTIFICATION_RETRY_LIMIT, userId, ex.getMessage());
            }
        }
        log.error("Đã hết {} lần thử gửi FCM cho userId={}. Thông báo vẫn được lưu trong lịch sử DB.",
                NOTIFICATION_RETRY_LIMIT, userId);
    }

    @Transactional(readOnly = true)
    public PagedResponse<NotificationResponseDTO> listNotifications(
            String providerId, Boolean isRead, int page, int size) {
        User currentUser = resolveUser(providerId);
        Pageable pageable = PaginationUtil.of(page, size);
        Page<Notification> pageData = (isRead != null)
                ? notificationRepository.findByUser_IdAndIsReadOrderByCreatedAtDesc(currentUser.getId(), isRead, pageable)
                : notificationRepository.findByUser_IdOrderByCreatedAtDesc(currentUser.getId(), pageable);
        return PagedResponse.from(pageData.map(this::toDto));
    }

    @Transactional(readOnly = true)
    public long getUnreadCount(String providerId) {
        User currentUser = resolveUser(providerId);
        return notificationRepository.countByUser_IdAndIsReadFalse(currentUser.getId());
    }

    @Transactional
    public NotificationResponseDTO markAsRead(String providerId, Long notificationId) {
        User currentUser = resolveUser(providerId);
        Notification notification = notificationRepository.findById(notificationId)
                .orElseThrow(() -> new NotFoundException("Không tìm thấy thông báo với ID: " + notificationId));

        if (notification.getUser() == null || !notification.getUser().getId().equals(currentUser.getId())) {
            throw new AccessDeniedException("Bạn không có quyền thao tác trên thông báo của người dùng khác.");
        }

        if (!Boolean.TRUE.equals(notification.getIsRead())) {
            notification.setIsRead(true);
            notification.setReadAt(LocalDateTime.now(BookingPolicyConstants.SYSTEM_ZONE_ID));
            notification = notificationRepository.save(notification);
        }
        return toDto(notification);
    }

    @Transactional
    public int markAllAsRead(String providerId) {
        User currentUser = resolveUser(providerId);
        return notificationRepository.markAllAsReadByUserId(
                currentUser.getId(),
                LocalDateTime.now(BookingPolicyConstants.SYSTEM_ZONE_ID));
    }

    private User resolveUser(String providerId) {
        return userAuthProviderRepository.findByProviderUserId(providerId)
                .orElseThrow(() -> new NotFoundException("User auth provider not found"))
                .getUser();
    }

    private NotificationResponseDTO toDto(Notification n) {
        return NotificationResponseDTO.builder()
                .notificationId(n.getNotificationId())
                .type(n.getType())
                .title(n.getTitle())
                .body(n.getBody())
                .referenceType(n.getReferenceType())
                .referenceId(n.getReferenceId())
                .isRead(n.getIsRead())
                .readAt(n.getReadAt())
                .createdAt(n.getCreatedAt())
                .build();
    }
}
