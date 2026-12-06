package com.example.hotelbooking.service;

import org.springframework.stereotype.Service;

import com.example.hotelbooking.dto.device.DeviceRegistrationRequest;
import com.example.hotelbooking.exception.AccessDeniedException;
import com.example.hotelbooking.exception.NotFoundException;
import com.example.hotelbooking.model.Device;
import com.example.hotelbooking.model.User;
import com.example.hotelbooking.model.UserAuthProvider;
import com.example.hotelbooking.repository.DeviceRepository;
import com.example.hotelbooking.repository.UserAuthProviderRepository;

import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class DeviceService {

    private final DeviceRepository deviceRepository;
    private final UserAuthProviderRepository userAuthProviderRepository;

    @Transactional
    public Boolean registerDevice(String providerId, DeviceRegistrationRequest request) {
        User user = resolveAuthenticatedUser(providerId, request.getUserId());

        Device device = deviceRepository.findFirstByUser_IdAndDeviceType(user.getId(), request.getDeviceType())
                .orElseGet(Device::new);

        device.setFcmToken(request.getFcmToken());
        device.setDeviceType(request.getDeviceType());
        device.setPlatform(request.getPlatform());
        device.setUser(user);

        deviceRepository.save(device);
        return true;
    }

    @Transactional
    public Boolean refreshDevice(String providerId, DeviceRegistrationRequest request) {
        User user = resolveAuthenticatedUser(providerId, request.getUserId());

        Device device = deviceRepository.findFirstByUser_IdAndDeviceType(user.getId(), request.getDeviceType())
                .orElseThrow(() -> {
                    if (deviceRepository.existsByDeviceType(request.getDeviceType())) {
                        return new AccessDeniedException("Bạn không có quyền cập nhật FCM token trên thiết bị của người khác.");
                    }
                    return new NotFoundException("Device not found");
                });

        device.setFcmToken(request.getFcmToken());
        if (request.getPlatform() != null && !request.getPlatform().isBlank()) {
            device.setPlatform(request.getPlatform());
        }

        deviceRepository.save(device);
        return true;
    }

    @Transactional
    public void unregisterDevice(String providerId, String deviceType) {
        User user = resolveAuthenticatedUser(providerId, null);
        if (deviceType != null && !deviceType.isBlank()) {
            deviceRepository.deleteByUser_IdAndDeviceType(user.getId(), deviceType.trim());
        }
    }

    private User resolveAuthenticatedUser(String providerId, Long requestedUserId) {
        if (providerId == null || providerId.isBlank()) {
            throw new AccessDeniedException("Yêu cầu đăng nhập hợp lệ để thao tác thiết bị.");
        }
        UserAuthProvider userAuthProvider = userAuthProviderRepository.findByProviderUserId(providerId)
                .orElseThrow(() -> new NotFoundException("UserAuthProvider not found"));
        User user = userAuthProvider.getUser();
        if (requestedUserId != null && !requestedUserId.equals(user.getId())) {
            throw new AccessDeniedException("Không được phép giả mạo userId của tài khoản khác.");
        }
        return user;
    }
}
