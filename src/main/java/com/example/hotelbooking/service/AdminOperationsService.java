package com.example.hotelbooking.service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.hotelbooking.config.RedisConfig;
import com.example.hotelbooking.enums.AccommodationStaffRoleEnum;
import com.example.hotelbooking.enums.ApprovalStatusEnum;
import com.example.hotelbooking.enums.BookingStatusEnum;
import com.example.hotelbooking.enums.StatusEnum;
import com.example.hotelbooking.enums.UserRoleEnum;
import com.example.hotelbooking.exception.BadRequestException;
import com.example.hotelbooking.exception.ConflictException;
import com.example.hotelbooking.exception.NotFoundException;
import com.example.hotelbooking.model.Accommodation;
import com.example.hotelbooking.model.AccommodationStaff;
import com.example.hotelbooking.model.Booking;
import com.example.hotelbooking.model.Review;
import com.example.hotelbooking.model.User;
import com.example.hotelbooking.repository.AccommodationRepository;
import com.example.hotelbooking.repository.AccommodationStaffRepository;
import com.example.hotelbooking.repository.BookingRepository;
import com.example.hotelbooking.repository.ReviewRepository;
import com.example.hotelbooking.repository.UserAuthProviderRepository;
import com.example.hotelbooking.repository.UserRepository;
import com.example.hotelbooking.util.BookingPolicyConstants;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class AdminOperationsService {

    private final AccommodationRepository accommodationRepository;
    private final AccommodationStaffRepository accommodationStaffRepository;
    private final UserRepository userRepository;
    private final UserAuthProviderRepository userAuthProviderRepository;
    private final ReviewRepository reviewRepository;
    private final BookingRepository bookingRepository;

    @Autowired(required = false)
    private AuditLogService auditLogService;

    @Transactional
    @CacheEvict(value = RedisConfig.CACHE_ACCOMMODATION_DETAIL, key = "#accommodationId")
    public Map<String, Object> updateAccommodationApproval(
            String adminProviderId, Long accommodationId, ApprovalStatusEnum newStatus, String reason) {
        if (newStatus == null) {
            throw new BadRequestException("Trạng thái phê duyệt (approvalStatus) không được để trống.");
        }
        if ((newStatus == ApprovalStatusEnum.REJECTED || newStatus == ApprovalStatusEnum.SUSPENDED)
                && (reason == null || reason.isBlank())) {
            throw new BadRequestException("Vui lòng nhập lý do khi từ chối hoặc tạm khóa cơ sở lưu trú.");
        }

        User admin = resolveUser(adminProviderId);
        Accommodation acc = accommodationRepository.findById(accommodationId)
                .orElseThrow(() -> new NotFoundException("Không tìm thấy cơ sở lưu trú #" + accommodationId));

        ApprovalStatusEnum oldStatus = acc.getApprovalStatus();
        acc.setApprovalStatus(newStatus);
        acc.setApprovalReason(reason != null ? reason.trim() : null);
        accommodationRepository.save(acc);

        if (auditLogService != null) {
            auditLogService.record(
                    admin.getId(), admin.getRole().name(), "ADMIN_APPROVE_ACCOMMODATION",
                    "ACCOMMODATION", String.valueOf(accommodationId),
                    Map.of("approvalStatus", oldStatus != null ? oldStatus.name() : "UNKNOWN"),
                    Map.of("approvalStatus", newStatus.name(), "reason", reason != null ? reason.trim() : ""));
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("accommodationId", acc.getAccommodationId());
        result.put("accommodationName", acc.getAccommodationName());
        result.put("approvalStatus", acc.getApprovalStatus());
        result.put("approvalReason", acc.getApprovalReason());
        return result;
    }

    @Transactional
    public Map<String, Object> assignHostToAccommodation(
            String adminProviderId, Long accommodationId, Long hostUserId, AccommodationStaffRoleEnum staffRole) {
        User admin = resolveUser(adminProviderId);
        Accommodation acc = accommodationRepository.findById(accommodationId)
                .filter(a -> !Boolean.TRUE.equals(a.getIsDeleted()))
                .orElseThrow(() -> new NotFoundException("Không tìm thấy cơ sở lưu trú #" + accommodationId));

        User hostUser = userRepository.findById(hostUserId)
                .filter(u -> !Boolean.TRUE.equals(u.getIsDeleted()))
                .orElseThrow(() -> new NotFoundException("Không tìm thấy tài khoản Host #" + hostUserId));

        if (hostUser.getRole() != UserRoleEnum.ROLE_HOST && hostUser.getRole() != UserRoleEnum.ROLE_ADMIN) {
            throw new BadRequestException("Tài khoản mục tiêu phải có vai trò ROLE_HOST để được gán quản lý cơ sở.");
        }

        List<AccommodationStaff> existing = accommodationStaffRepository.findByUser_Id(hostUserId);
        boolean alreadyAssigned = existing.stream()
                .anyMatch(s -> s.getAccommodation() != null
                        && accommodationId.equals(s.getAccommodation().getAccommodationId())
                        && !Boolean.TRUE.equals(s.getIsDeleted()));
        if (alreadyAssigned) {
            throw new ConflictException("HOST_ALREADY_ASSIGNED",
                    "Tài khoản này đã được gán vào cơ sở lưu trú #" + accommodationId + ".");
        }

        AccommodationStaffRoleEnum targetRole = staffRole != null ? staffRole : AccommodationStaffRoleEnum.ROLE_MANAGER;
        AccommodationStaff staff = new AccommodationStaff();
        staff.setAccommodation(acc);
        staff.setUser(hostUser);
        staff.setRole(targetRole);
        staff.setStatus(StatusEnum.ACTIVE);
        staff.setIsDeleted(false);
        AccommodationStaff saved = accommodationStaffRepository.save(staff);

        if (auditLogService != null) {
            auditLogService.record(
                    admin.getId(), admin.getRole().name(), "ADMIN_ASSIGN_HOST",
                    "ACCOMMODATION_STAFF", String.valueOf(saved.getAccommodationStaffId()),
                    null,
                    Map.of("accommodationId", accommodationId, "hostUserId", hostUserId, "role", targetRole.name()));
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("accommodationStaffId", saved.getAccommodationStaffId());
        result.put("accommodationId", accommodationId);
        result.put("userId", hostUserId);
        result.put("role", targetRole);
        result.put("status", saved.getStatus());
        return result;
    }

    @Transactional
    @CacheEvict(value = RedisConfig.CACHE_ROOM_TYPE_DETAIL, allEntries = true)
    public Map<String, Object> moderateReview(
            String adminProviderId, Long reviewId, boolean hidden, String reason) {
        if (hidden && (reason == null || reason.isBlank())) {
            throw new BadRequestException("Vui lòng nhập lý do khi ẩn đánh giá vi phạm.");
        }
        User admin = resolveUser(adminProviderId);
        Review review = reviewRepository.findById(reviewId)
                .orElseThrow(() -> new NotFoundException("Không tìm thấy đánh giá #" + reviewId));

        boolean oldHidden = Boolean.TRUE.equals(review.getIsHidden());
        review.setIsHidden(hidden);
        review.setModerationReason(hidden ? reason.trim() : null);
        review.setModeratedBy(admin.getId());
        review.setModeratedAt(LocalDateTime.now(BookingPolicyConstants.SYSTEM_ZONE_ID));
        reviewRepository.save(review);

        if (auditLogService != null) {
            auditLogService.record(
                    admin.getId(), admin.getRole().name(), "ADMIN_MODERATE_REVIEW",
                    "REVIEW", String.valueOf(reviewId),
                    Map.of("isHidden", oldHidden),
                    Map.of("isHidden", hidden, "reason", reason != null ? reason.trim() : ""));
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("reviewId", review.getReviewId());
        result.put("isHidden", review.getIsHidden());
        result.put("moderationReason", review.getModerationReason());
        result.put("moderatedBy", review.getModeratedBy());
        result.put("moderatedAt", review.getModeratedAt());
        return result;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getPlatformAnalytics() {
        long totalUsers = userRepository.count();
        List<Accommodation> allAccommodations = accommodationRepository.findAll();
        long activeAccommodations = allAccommodations.stream()
                .filter(a -> !Boolean.TRUE.equals(a.getIsDeleted())).count();
        long approvedAccommodations = allAccommodations.stream()
                .filter(a -> !Boolean.TRUE.equals(a.getIsDeleted())
                        && a.getApprovalStatus() == ApprovalStatusEnum.APPROVED).count();
        long pendingAccommodations = allAccommodations.stream()
                .filter(a -> !Boolean.TRUE.equals(a.getIsDeleted())
                        && a.getApprovalStatus() == ApprovalStatusEnum.PENDING).count();

        List<Booking> allBookings = bookingRepository.findAll();
        long totalBookings = allBookings.size();
        long confirmedBookings = allBookings.stream().filter(b -> b.getStatus() == BookingStatusEnum.CONFIRMED).count();
        long checkedOutBookings = allBookings.stream().filter(b -> b.getStatus() == BookingStatusEnum.CHECKED_OUT).count();
        long canceledBookings = allBookings.stream().filter(b -> b.getStatus() == BookingStatusEnum.CANCELED).count();
        BigDecimal totalRevenue = allBookings.stream()
                .filter(b -> b.getStatus() == BookingStatusEnum.CONFIRMED
                        || b.getStatus() == BookingStatusEnum.CHECKED_IN
                        || b.getStatus() == BookingStatusEnum.CHECKED_OUT)
                .map(b -> b.getFinalPrice() != null ? BigDecimal.valueOf(b.getFinalPrice()) : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        Map<String, Object> analytics = new LinkedHashMap<>();
        analytics.put("totalUsers", totalUsers);
        analytics.put("totalAccommodations", activeAccommodations);
        analytics.put("approvedAccommodations", approvedAccommodations);
        analytics.put("pendingAccommodations", pendingAccommodations);
        analytics.put("totalBookings", totalBookings);
        analytics.put("confirmedBookings", confirmedBookings);
        analytics.put("checkedOutBookings", checkedOutBookings);
        analytics.put("canceledBookings", canceledBookings);
        analytics.put("totalPlatformRevenue", totalRevenue);
        return analytics;
    }

    private User resolveUser(String providerId) {
        return userAuthProviderRepository.findByProviderUserId(providerId)
                .orElseThrow(() -> new NotFoundException("User auth provider not found"))
                .getUser();
    }
}
