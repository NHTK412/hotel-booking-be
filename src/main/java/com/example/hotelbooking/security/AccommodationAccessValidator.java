package com.example.hotelbooking.security;

import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import com.example.hotelbooking.enums.AccommodationStaffRoleEnum;
import com.example.hotelbooking.enums.StatusEnum;
import com.example.hotelbooking.enums.UserRoleEnum;
import com.example.hotelbooking.exception.AccessDeniedException;
import com.example.hotelbooking.model.AccommodationStaff;
import com.example.hotelbooking.model.User;
import com.example.hotelbooking.model.UserAuthProvider;

/**
 * Helper kiểm tra phân quyền phạm vi cơ sở lưu trú (Resource-Scoped RBAC)
 * cho 4 vai trò: ADMIN, MANAGER, RECEPTIONIST, CUSTOMER.
 */
public final class AccommodationAccessValidator {

    private AccommodationAccessValidator() {
    }

    public static boolean isUserActive(User user) {
        return user != null
                && !Boolean.TRUE.equals(user.getIsDeleted())
                && !Boolean.FALSE.equals(user.getIsActive())
                && user.getStatus() != StatusEnum.INACTIVE;
    }

    public static boolean isActiveStaffAssignment(AccommodationStaff staff) {
        return staff != null
                && !Boolean.TRUE.equals(staff.getIsDeleted())
                && staff.getStatus() == StatusEnum.ACTIVE
                && staff.getAccommodation() != null
                && !Boolean.TRUE.equals(staff.getAccommodation().getIsDeleted());
    }

    public static boolean isActiveStaffAssignmentAllowDeletedAccommodation(AccommodationStaff staff) {
        return staff != null
                && !Boolean.TRUE.equals(staff.getIsDeleted())
                && staff.getStatus() == StatusEnum.ACTIVE
                && staff.getAccommodation() != null;
    }

    public static AccommodationStaff requireActiveStaff(UserAuthProvider authProvider, Long accommodationId) {
        User user = requireValidUser(authProvider);
        if (user.getRole() == UserRoleEnum.ROLE_ADMIN) {
            return null;
        }
        List<AccommodationStaff> assignments = user.getAccommodationStaffs();
        if (assignments == null || assignments.isEmpty()) {
            throw new AccessDeniedException("Bạn không có quyền truy cập cơ sở lưu trú này.");
        }
        return assignments.stream()
                .filter(AccommodationAccessValidator::isActiveStaffAssignment)
                .filter(s -> s.getAccommodation().getAccommodationId().equals(accommodationId))
                .findFirst()
                .orElseThrow(() -> new AccessDeniedException(
                        "Bạn không có quyền truy cập hoặc tài khoản nhân sự tại cơ sở lưu trú này đã bị khóa."));
    }

    public static void requireActiveManager(UserAuthProvider authProvider, Long accommodationId) {
        requireActiveManager(authProvider, accommodationId,
                "Chỉ Quản lý khách sạn (ROLE_MANAGER) đang hoạt động mới có quyền thực hiện thao tác này.");
    }

    public static void requireActiveManager(UserAuthProvider authProvider, Long accommodationId, String deniedMessage) {
        User user = requireValidUser(authProvider);
        if (user.getRole() == UserRoleEnum.ROLE_ADMIN) {
            return;
        }
        List<AccommodationStaff> assignments = user.getAccommodationStaffs();
        boolean isManager = assignments != null && assignments.stream()
                .filter(AccommodationAccessValidator::isActiveStaffAssignment)
                .anyMatch(s -> s.getAccommodation().getAccommodationId().equals(accommodationId)
                        && s.getRole() == AccommodationStaffRoleEnum.ROLE_MANAGER);
        if (!isManager) {
            throw new AccessDeniedException(deniedMessage);
        }
    }

    public static Set<Long> getActiveStaffAccommodationIds(UserAuthProvider authProvider) {
        User user = requireValidUser(authProvider);
        List<AccommodationStaff> assignments = user.getAccommodationStaffs();
        if (assignments == null || assignments.isEmpty()) {
            return Collections.emptySet();
        }
        Set<Long> activeIds = assignments.stream()
                .filter(AccommodationAccessValidator::isActiveStaffAssignment)
                .map(s -> s.getAccommodation().getAccommodationId())
                .collect(Collectors.toSet());
        if (activeIds.isEmpty()) {
            throw new AccessDeniedException("Tài khoản nhân sự của bạn hiện không có cơ sở lưu trú nào đang hoạt động.");
        }
        return activeIds;
    }

    public static List<Long> getActiveManagerAccommodationIds(User user) {
        if (!isUserActive(user)) {
            throw new AccessDeniedException("Tài khoản đã bị khóa hoặc không hợp lệ.");
        }
        List<AccommodationStaff> assignments = user.getAccommodationStaffs();
        if (assignments == null || assignments.isEmpty()) {
            return List.of();
        }
        return assignments.stream()
                .filter(AccommodationAccessValidator::isActiveStaffAssignment)
                .filter(s -> s.getRole() == AccommodationStaffRoleEnum.ROLE_MANAGER)
                .map(s -> s.getAccommodation().getAccommodationId())
                .distinct()
                .toList();
    }

    public static boolean hasAdminAuthority(CustomUserDetails principal) {
        if (principal == null || principal.getAuthorities() == null) {
            return false;
        }
        return principal.getAuthorities().stream()
                .anyMatch(a -> UserRoleEnum.ROLE_ADMIN.name().equals(a.getAuthority()));
    }

    private static User requireValidUser(UserAuthProvider authProvider) {
        if (authProvider == null || !isUserActive(authProvider.getUser())) {
            throw new AccessDeniedException("Tài khoản không hợp lệ hoặc đã bị khóa.");
        }
        return authProvider.getUser();
    }
}
