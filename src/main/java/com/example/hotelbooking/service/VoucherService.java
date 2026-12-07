package com.example.hotelbooking.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.Locale;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.hotelbooking.dto.common.PagedResponse;
import com.example.hotelbooking.dto.voucher.VoucherRequestDTO;
import com.example.hotelbooking.dto.voucher.VoucherResponseDTO;
import com.example.hotelbooking.dto.voucher.VoucherValidateRequestDTO;
import com.example.hotelbooking.dto.voucher.VoucherValidateResponseDTO;
import com.example.hotelbooking.enums.StatusEnum;
import com.example.hotelbooking.enums.UserRoleEnum;
import com.example.hotelbooking.enums.VoucherDiscountTypeEnum;
import com.example.hotelbooking.enums.VoucherScopeEnum;
import com.example.hotelbooking.enums.VoucherUsageStatusEnum;
import com.example.hotelbooking.event.VoucherRedeemedEvent;
import com.example.hotelbooking.event.VoucherReleasedEvent;
import com.example.hotelbooking.exception.AccessDeniedException;
import com.example.hotelbooking.exception.BadRequestException;
import com.example.hotelbooking.exception.ConflictException;
import com.example.hotelbooking.exception.NotFoundException;
import com.example.hotelbooking.model.Accommodation;
import com.example.hotelbooking.model.Booking;
import com.example.hotelbooking.model.User;
import com.example.hotelbooking.model.UserAuthProvider;
import com.example.hotelbooking.model.Voucher;
import com.example.hotelbooking.model.VoucherUsage;
import com.example.hotelbooking.repository.AccommodationRepository;
import com.example.hotelbooking.repository.UserAuthProviderRepository;
import com.example.hotelbooking.repository.VoucherRepository;
import com.example.hotelbooking.repository.VoucherUsageRepository;
import com.example.hotelbooking.security.AccommodationAccessValidator;
import com.example.hotelbooking.util.BookingPolicyConstants;
import com.example.hotelbooking.util.PaginationUtil;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class VoucherService {

    public static final boolean FEATURE_VOUCHER_ENABLED = true;
    public static final int MAX_VOUCHERS_PER_BOOKING = 1;
    public static final boolean ALLOW_VOUCHER_DELETE_WITH_USAGE = false;

    private final VoucherRepository voucherRepository;
    private final VoucherUsageRepository voucherUsageRepository;
    private final AccommodationRepository accommodationRepository;
    private final UserAuthProviderRepository userAuthProviderRepository;
    private final ApplicationEventPublisher eventPublisher;

    @Transactional
    public VoucherResponseDTO createVoucher(String providerId, VoucherRequestDTO dto) {
        UserAuthProvider auth = resolveAuth(providerId);
        validateRequestDatesAndValues(dto);

        String normalizedCode = normalizeCode(dto.getCode());
        if (voucherRepository.existsByCodeIgnoreCase(normalizedCode)) {
            throw new ConflictException("VOUCHER_CODE_EXISTS", "Mã voucher '" + normalizedCode + "' đã tồn tại.");
        }

        Accommodation targetAccommodation = resolveAndAuthorizeScope(auth, dto.getScope(), dto.getAccommodationId());

        Voucher voucher = Voucher.builder()
                .code(normalizedCode)
                .scope(dto.getScope())
                .accommodation(targetAccommodation)
                .discountType(dto.getDiscountType())
                .discountValue(dto.getDiscountValue().setScale(2, RoundingMode.HALF_UP))
                .maxDiscountAmount(dto.getMaxDiscountAmount() != null
                        ? dto.getMaxDiscountAmount().setScale(2, RoundingMode.HALF_UP)
                        : null)
                .minOrderValue(dto.getMinOrderValue() != null
                        ? dto.getMinOrderValue().setScale(2, RoundingMode.HALF_UP)
                        : BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP))
                .totalQuota(dto.getTotalQuota())
                .usedCount(0)
                .maxUsagePerUser(dto.getMaxUsagePerUser() != null ? dto.getMaxUsagePerUser() : 1)
                .startAt(dto.getStartAt())
                .endAt(dto.getEndAt())
                .status(dto.getStatus() != null ? dto.getStatus() : StatusEnum.ACTIVE)
                .isDeleted(false)
                .build();

        return toDto(voucherRepository.save(voucher));
    }

    @Transactional
    public VoucherResponseDTO updateVoucher(String providerId, Long voucherId, VoucherRequestDTO dto) {
        UserAuthProvider auth = resolveAuth(providerId);
        validateRequestDatesAndValues(dto);

        Voucher voucher = voucherRepository.findById(voucherId)
                .filter(v -> !Boolean.TRUE.equals(v.getIsDeleted()))
                .orElseThrow(() -> new NotFoundException("Không tìm thấy voucher với ID: " + voucherId));

        authorizeVoucherManagement(auth, voucher);

        String normalizedCode = normalizeCode(dto.getCode());
        if (!voucher.getCode().equalsIgnoreCase(normalizedCode)
                && voucherRepository.existsByCodeIgnoreCase(normalizedCode)) {
            throw new ConflictException("VOUCHER_CODE_EXISTS", "Mã voucher '" + normalizedCode + "' đã tồn tại.");
        }

        if (dto.getTotalQuota() < voucher.getUsedCount()) {
            throw new BadRequestException("Tổng lượt sử dụng mới không được nhỏ hơn số lượt đã dùng (" + voucher.getUsedCount() + ").");
        }

        Accommodation targetAccommodation = resolveAndAuthorizeScope(auth, dto.getScope(), dto.getAccommodationId());

        voucher.setCode(normalizedCode);
        voucher.setScope(dto.getScope());
        voucher.setAccommodation(targetAccommodation);
        voucher.setDiscountType(dto.getDiscountType());
        voucher.setDiscountValue(dto.getDiscountValue().setScale(2, RoundingMode.HALF_UP));
        voucher.setMaxDiscountAmount(dto.getMaxDiscountAmount() != null
                ? dto.getMaxDiscountAmount().setScale(2, RoundingMode.HALF_UP)
                : null);
        voucher.setMinOrderValue(dto.getMinOrderValue() != null
                ? dto.getMinOrderValue().setScale(2, RoundingMode.HALF_UP)
                : BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));
        voucher.setTotalQuota(dto.getTotalQuota());
        voucher.setMaxUsagePerUser(dto.getMaxUsagePerUser() != null ? dto.getMaxUsagePerUser() : 1);
        voucher.setStartAt(dto.getStartAt());
        voucher.setEndAt(dto.getEndAt());
        if (dto.getStatus() != null) {
            voucher.setStatus(dto.getStatus());
        }

        return toDto(voucherRepository.save(voucher));
    }

    @Transactional
    public VoucherResponseDTO updateVoucherStatus(String providerId, Long voucherId, StatusEnum status) {
        UserAuthProvider auth = resolveAuth(providerId);
        Voucher voucher = voucherRepository.findById(voucherId)
                .filter(v -> !Boolean.TRUE.equals(v.getIsDeleted()))
                .orElseThrow(() -> new NotFoundException("Không tìm thấy voucher với ID: " + voucherId));

        authorizeVoucherManagement(auth, voucher);
        voucher.setStatus(status);
        return toDto(voucherRepository.save(voucher));
    }

    @Transactional
    public void deleteVoucher(String providerId, Long voucherId) {
        UserAuthProvider auth = resolveAuth(providerId);
        Voucher voucher = voucherRepository.findById(voucherId)
                .filter(v -> !Boolean.TRUE.equals(v.getIsDeleted()))
                .orElseThrow(() -> new NotFoundException("Không tìm thấy voucher với ID: " + voucherId));

        authorizeVoucherManagement(auth, voucher);

        if (!ALLOW_VOUCHER_DELETE_WITH_USAGE && voucher.getUsedCount() != null && voucher.getUsedCount() > 0) {
            throw new ConflictException("VOUCHER_IN_USE",
                    "Không thể xóa voucher đã có người sử dụng. Vui lòng chuyển sang trạng thái INACTIVE.");
        }

        voucher.setIsDeleted(true);
        voucher.setStatus(StatusEnum.INACTIVE);
        voucher.setDeletedAt(LocalDateTime.now(BookingPolicyConstants.SYSTEM_ZONE_ID));
        voucherRepository.save(voucher);
    }

    @Transactional
    public VoucherResponseDTO restoreVoucher(String providerId, Long voucherId) {
        UserAuthProvider auth = resolveAuth(providerId);
        Voucher voucher = voucherRepository.findById(voucherId)
                .filter(v -> Boolean.TRUE.equals(v.getIsDeleted()))
                .orElseThrow(() -> new NotFoundException("Không tìm thấy voucher đã xóa với ID: " + voucherId));

        authorizeVoucherManagement(auth, voucher);

        voucher.setIsDeleted(false);
        voucher.setDeletedAt(null);
        voucher.setStatus(StatusEnum.ACTIVE);
        return toDto(voucherRepository.save(voucher));
    }

    @Transactional(readOnly = true)
    public PagedResponse<VoucherResponseDTO> listAvailableVouchers(Long accommodationId, int page, int size) {
        Pageable pageable = PaginationUtil.of(page, size);
        LocalDateTime now = LocalDateTime.now(BookingPolicyConstants.SYSTEM_ZONE_ID);
        Page<VoucherResponseDTO> result = voucherRepository
                .findAvailablePublicVouchers(accommodationId, now, pageable)
                .map(this::toDto);
        return PagedResponse.from(result);
    }

    @Transactional(readOnly = true)
    public PagedResponse<VoucherResponseDTO> listManagedVouchers(
            String providerId, Long accommodationId, int page, int size) {
        return listManagedVouchers(providerId, accommodationId, false, page, size);
    }

    @Transactional(readOnly = true)
    public PagedResponse<VoucherResponseDTO> listManagedVouchers(
            String providerId, Long accommodationId, boolean isDeleted, int page, int size) {
        UserAuthProvider auth = resolveAuth(providerId);
        Pageable pageable = PaginationUtil.of(page, size);

        if (auth.getUser().getRole() == UserRoleEnum.ROLE_ADMIN) {
            Page<Voucher> pageData = (accommodationId != null)
                    ? voucherRepository.findByAccommodation_AccommodationIdAndIsDeleted(accommodationId, isDeleted, pageable)
                    : voucherRepository.findByIsDeleted(isDeleted, pageable);
            return PagedResponse.from(pageData.map(this::toDto));
        }

        if (accommodationId == null) {
            throw new BadRequestException("Vui lòng truyền accommodationId để xem danh sách voucher của cơ sở.");
        }
        AccommodationAccessValidator.requireActiveManager(auth, accommodationId);
        Page<Voucher> pageData = voucherRepository.findByAccommodation_AccommodationIdAndIsDeleted(
                accommodationId, isDeleted, pageable);
        return PagedResponse.from(pageData.map(this::toDto));
    }

    @Transactional(readOnly = true)
    public VoucherValidateResponseDTO validateVoucher(String providerId, VoucherValidateRequestDTO req) {
        UserAuthProvider auth = resolveAuth(providerId);
        String code = normalizeCode(req.getCode());

        Voucher voucher = voucherRepository.findByCodeIgnoreCaseAndIsDeletedFalse(code)
                .orElseThrow(() -> new NotFoundException("Mã voucher '" + code + "' không tồn tại."));

        validateEligibility(voucher, auth.getUser().getId(), req.getAccommodationId(), req.getOrderAmount());

        BigDecimal discount = calculateDiscount(voucher, req.getOrderAmount());
        BigDecimal finalAmount = req.getOrderAmount().subtract(discount).max(BigDecimal.ZERO)
                .setScale(2, RoundingMode.HALF_UP);

        return VoucherValidateResponseDTO.builder()
                .valid(true)
                .voucherId(voucher.getVoucherId())
                .code(voucher.getCode())
                .discountAmount(discount)
                .finalAmount(finalAmount)
                .message("Áp dụng mã khuyến mãi thành công.")
                .build();
    }

    @Transactional
    public BigDecimal redeemVoucherForBooking(
            String rawCode, User user, Booking booking, Long accommodationId, BigDecimal orderAmount) {
        String code = normalizeCode(rawCode);
        Voucher voucher = voucherRepository.findByCodeForUpdate(code)
                .orElseThrow(() -> new NotFoundException("Mã voucher '" + code + "' không tồn tại."));

        validateEligibility(voucher, user.getId(), accommodationId, orderAmount);

        BigDecimal discount = calculateDiscount(voucher, orderAmount);

        voucher.setUsedCount(voucher.getUsedCount() + 1);
        voucherRepository.save(voucher);

        VoucherUsage usage = VoucherUsage.builder()
                .voucher(voucher)
                .booking(booking)
                .user(user)
                .discountAmount(discount)
                .status(VoucherUsageStatusEnum.APPLIED)
                .build();
        voucherUsageRepository.save(usage);

        eventPublisher.publishEvent(new VoucherRedeemedEvent(
                voucher.getVoucherId(),
                voucher.getCode(),
                booking.getBookingId(),
                user.getId(),
                discount));

        return discount;
    }

    @Transactional
    public void releaseVoucherForBooking(Long bookingId, String reason) {
        voucherUsageRepository.findByBooking_BookingIdAndStatus(bookingId, VoucherUsageStatusEnum.APPLIED)
                .ifPresent(usage -> {
                    Voucher lockedVoucher = voucherRepository.findByIdForUpdate(usage.getVoucher().getVoucherId())
                            .orElse(null);
                    usage.setStatus(VoucherUsageStatusEnum.RELEASED);
                    usage.setReleasedAt(LocalDateTime.now(BookingPolicyConstants.SYSTEM_ZONE_ID));
                    voucherUsageRepository.save(usage);

                    if (lockedVoucher != null) {
                        int updatedCount = Math.max(0, lockedVoucher.getUsedCount() - 1);
                        lockedVoucher.setUsedCount(updatedCount);
                        voucherRepository.save(lockedVoucher);

                        eventPublisher.publishEvent(new VoucherReleasedEvent(
                                lockedVoucher.getVoucherId(),
                                lockedVoucher.getCode(),
                                bookingId,
                                usage.getUser().getId(),
                                reason));
                    }
                });
    }

    @Transactional(readOnly = true)
    public java.util.Optional<VoucherUsage> findUsageForBooking(Long bookingId) {
        if (bookingId == null) {
            return java.util.Optional.empty();
        }
        return voucherUsageRepository.findByBooking_BookingId(bookingId);
    }

    public BigDecimal calculateDiscount(Voucher voucher, BigDecimal orderAmount) {
        BigDecimal discount;
        if (voucher.getDiscountType() == VoucherDiscountTypeEnum.PERCENTAGE) {
            discount = orderAmount
                    .multiply(voucher.getDiscountValue())
                    .divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
            if (voucher.getMaxDiscountAmount() != null
                    && discount.compareTo(voucher.getMaxDiscountAmount()) > 0) {
                discount = voucher.getMaxDiscountAmount();
            }
        } else {
            discount = voucher.getDiscountValue();
        }
        if (discount.compareTo(orderAmount) > 0) {
            discount = orderAmount;
        }
        return discount.max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
    }

    private void validateEligibility(Voucher voucher, Long userId, Long accommodationId, BigDecimal orderAmount) {
        if (voucher.getStatus() != StatusEnum.ACTIVE) {
            throw new BadRequestException("VOUCHER_INACTIVE", "Mã voucher hiện đang tạm ngưng hoạt động.");
        }

        LocalDateTime now = LocalDateTime.now(BookingPolicyConstants.SYSTEM_ZONE_ID);
        if (now.isBefore(voucher.getStartAt())) {
            throw new BadRequestException("VOUCHER_NOT_STARTED", "Mã voucher chưa đến thời gian áp dụng.");
        }
        if (now.isAfter(voucher.getEndAt())) {
            throw new BadRequestException("VOUCHER_EXPIRED", "Mã voucher đã hết hạn sử dụng.");
        }

        if (voucher.getScope() == VoucherScopeEnum.ACCOMMODATION) {
            Long voucherAccId = voucher.getAccommodation() != null
                    ? voucher.getAccommodation().getAccommodationId()
                    : null;
            if (voucherAccId == null || !voucherAccId.equals(accommodationId)) {
                throw new BadRequestException("VOUCHER_SCOPE_MISMATCH",
                        "Mã voucher này không áp dụng cho cơ sở lưu trú bạn đang chọn.");
            }
        }

        if (orderAmount.compareTo(voucher.getMinOrderValue()) < 0) {
            throw new BadRequestException("VOUCHER_MIN_ORDER_NOT_MET",
                    "Giá trị đơn hàng chưa đạt mức tối thiểu (" + voucher.getMinOrderValue() + " VND) để áp dụng voucher.");
        }

        if (voucher.getUsedCount() >= voucher.getTotalQuota()) {
            throw new ConflictException("VOUCHER_EXHAUSTED", "Mã voucher đã hết lượt sử dụng.");
        }

        long userUsed = voucherUsageRepository.countByVoucher_VoucherIdAndUser_IdAndStatus(
                voucher.getVoucherId(), userId, VoucherUsageStatusEnum.APPLIED);
        if (userUsed >= voucher.getMaxUsagePerUser()) {
            throw new ConflictException("VOUCHER_USER_LIMIT_REACHED",
                    "Bạn đã sử dụng hết số lượt cho phép của mã voucher này.");
        }
    }

    private void validateRequestDatesAndValues(VoucherRequestDTO dto) {
        if (!dto.getEndAt().isAfter(dto.getStartAt())) {
            throw new BadRequestException("Thời gian kết thúc phải sau thời gian bắt đầu.");
        }
        if (dto.getDiscountType() == VoucherDiscountTypeEnum.PERCENTAGE
                && dto.getDiscountValue().compareTo(BigDecimal.valueOf(100)) > 0) {
            throw new BadRequestException("Mức giảm theo phần trăm không được vượt quá 100%.");
        }
    }

    private Accommodation resolveAndAuthorizeScope(
            UserAuthProvider auth, VoucherScopeEnum scope, Long accommodationId) {
        UserRoleEnum role = auth.getUser().getRole();
        if (scope == VoucherScopeEnum.PLATFORM) {
            if (role != UserRoleEnum.ROLE_ADMIN) {
                throw new AccessDeniedException("Chỉ Quản trị viên (Admin) mới có quyền tạo voucher toàn sàn (PLATFORM).");
            }
            return null;
        }

        if (accommodationId == null) {
            throw new BadRequestException("Voucher cấp cơ sở (ACCOMMODATION) bắt buộc phải truyền accommodationId.");
        }
        AccommodationAccessValidator.requireActiveManager(auth, accommodationId);
        return accommodationRepository.findById(accommodationId)
                .filter(a -> !Boolean.TRUE.equals(a.getIsDeleted()))
                .orElseThrow(() -> new NotFoundException("Không tìm thấy cơ sở lưu trú với ID: " + accommodationId));
    }

    private void authorizeVoucherManagement(UserAuthProvider auth, Voucher voucher) {
        if (auth.getUser().getRole() == UserRoleEnum.ROLE_ADMIN) {
            return;
        }
        if (voucher.getScope() == VoucherScopeEnum.PLATFORM || voucher.getAccommodation() == null) {
            throw new AccessDeniedException("Bạn không có quyền quản lý voucher toàn sàn.");
        }
        AccommodationAccessValidator.requireActiveManager(auth, voucher.getAccommodation().getAccommodationId());
    }

    private UserAuthProvider resolveAuth(String providerId) {
        return userAuthProviderRepository.findByProviderUserId(providerId)
                .orElseThrow(() -> new NotFoundException("User auth provider not found"));
    }

    private String normalizeCode(String rawCode) {
        if (rawCode == null || rawCode.isBlank()) {
            throw new BadRequestException("Mã voucher không được để trống.");
        }
        return rawCode.trim().toUpperCase(Locale.ROOT);
    }

    private VoucherResponseDTO toDto(Voucher v) {
        int remaining = Math.max(0, v.getTotalQuota() - v.getUsedCount());
        return VoucherResponseDTO.builder()
                .voucherId(v.getVoucherId())
                .code(v.getCode())
                .scope(v.getScope())
                .accommodationId(v.getAccommodation() != null ? v.getAccommodation().getAccommodationId() : null)
                .accommodationName(v.getAccommodation() != null ? v.getAccommodation().getAccommodationName() : null)
                .discountType(v.getDiscountType())
                .discountValue(v.getDiscountValue())
                .maxDiscountAmount(v.getMaxDiscountAmount())
                .minOrderValue(v.getMinOrderValue())
                .totalQuota(v.getTotalQuota())
                .usedCount(v.getUsedCount())
                .remainingQuota(remaining)
                .maxUsagePerUser(v.getMaxUsagePerUser())
                .startAt(v.getStartAt())
                .endAt(v.getEndAt())
                .status(v.getStatus())
                .createdAt(v.getCreatedAt())
                .build();
    }
}
