package com.example.hotelbooking.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.hotelbooking.dto.common.PagedResponse;
import com.example.hotelbooking.dto.voucher.GiftVoucherRequestDTO;
import com.example.hotelbooking.dto.voucher.GiftVoucherResponseDTO;
import com.example.hotelbooking.dto.voucher.UserVoucherWalletItemDTO;
import com.example.hotelbooking.dto.voucher.VoucherRequestDTO;
import com.example.hotelbooking.dto.voucher.VoucherResponseDTO;
import com.example.hotelbooking.dto.voucher.VoucherValidateRequestDTO;
import com.example.hotelbooking.dto.voucher.VoucherValidateResponseDTO;
import com.example.hotelbooking.enums.BookingStatusEnum;
import com.example.hotelbooking.enums.NotificationTypeEnum;
import com.example.hotelbooking.enums.StatusEnum;
import com.example.hotelbooking.enums.UserRoleEnum;
import com.example.hotelbooking.enums.UserVoucherSourceEnum;
import com.example.hotelbooking.enums.VoucherDiscountTypeEnum;
import com.example.hotelbooking.enums.VoucherGiftTargetEnum;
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
import com.example.hotelbooking.model.UserVoucher;
import com.example.hotelbooking.model.Voucher;
import com.example.hotelbooking.model.VoucherUsage;
import com.example.hotelbooking.repository.AccommodationRepository;
import com.example.hotelbooking.repository.UserAuthProviderRepository;
import com.example.hotelbooking.repository.UserRepository;
import com.example.hotelbooking.repository.UserVoucherRepository;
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
    private static final String AUTO_CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final SecureRandom CODE_RANDOM = new SecureRandom();
    private static final List<BookingStatusEnum> PAST_GUEST_STATUSES = List.of(
            BookingStatusEnum.CONFIRMED,
            BookingStatusEnum.CHECKED_IN,
            BookingStatusEnum.CHECKED_OUT);

    private final VoucherRepository voucherRepository;
    private final VoucherUsageRepository voucherUsageRepository;
    private final AccommodationRepository accommodationRepository;
    private final UserAuthProviderRepository userAuthProviderRepository;
    private final ApplicationEventPublisher eventPublisher;

    @Autowired(required = false)
    private UserVoucherRepository userVoucherRepository;

    @Autowired(required = false)
    private UserRepository userRepository;

    @Autowired(required = false)
    private NotificationService notificationService;

    @Transactional
    public VoucherResponseDTO createVoucher(String providerId, VoucherRequestDTO dto) {
        UserAuthProvider auth = resolveAuth(providerId);
        validateRequestDatesAndValues(dto);

        Accommodation targetAccommodation = resolveAndAuthorizeScope(auth, dto.getScope(), dto.getAccommodationId());

        String normalizedCode;
        if (dto.getCode() == null || dto.getCode().isBlank()) {
            normalizedCode = generateUniqueCode(dto.getScope(), targetAccommodation);
        } else {
            normalizedCode = normalizeCode(dto.getCode());
            validateCustomCodeFormat(normalizedCode);
            if (voucherRepository.existsByCodeIgnoreCase(normalizedCode)) {
                throw new ConflictException("VOUCHER_CODE_EXISTS",
                        "Mã voucher '" + normalizedCode + "' đã tồn tại. Vui lòng để trống để hệ thống tự sinh mã duy nhất hoặc chọn mã khác.");
            }
        }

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

    // =========================================================================
    // VÍ VOUCHER KHÁCH HÀNG & TẶNG VOUCHER (SÀN / CƠ SỞ)
    // =========================================================================

    @Transactional(readOnly = true)
    public List<UserVoucherWalletItemDTO> getMyVoucherWallet(
            String providerId, Long accommodationId, BigDecimal orderAmount) {
        UserAuthProvider auth = resolveAuth(providerId);
        Long userId = auth.getUser().getId();
        if (userVoucherRepository == null) {
            return List.of();
        }
        LocalDateTime now = LocalDateTime.now(BookingPolicyConstants.SYSTEM_ZONE_ID);
        List<UserVoucher> savedList = userVoucherRepository.findWalletByUserId(userId);
        List<UserVoucherWalletItemDTO> items = new ArrayList<>();
        for (UserVoucher uv : savedList) {
            Voucher v = uv.getVoucher();
            // Nếu lọc theo accommodationId (ở màn thanh toán), chỉ giữ mã PLATFORM hoặc mã đúng cơ sở đó
            if (accommodationId != null && v.getScope() == VoucherScopeEnum.ACCOMMODATION) {
                Long vAccId = v.getAccommodation() != null ? v.getAccommodation().getAccommodationId() : null;
                if (vAccId == null || !vAccId.equals(accommodationId)) {
                    continue;
                }
            }
            items.add(toWalletItemDto(uv, userId, accommodationId, orderAmount, now));
        }
        return items;
    }

    @Transactional
    public UserVoucherWalletItemDTO saveVoucherToWallet(String providerId, String rawCode) {
        UserAuthProvider auth = resolveAuth(providerId);
        User user = auth.getUser();
        String code = normalizeCode(rawCode);

        Voucher voucher = voucherRepository.findByCodeIgnoreCaseAndIsDeletedFalse(code)
                .orElseThrow(() -> new NotFoundException("Mã voucher '" + code + "' không tồn tại."));

        LocalDateTime now = LocalDateTime.now(BookingPolicyConstants.SYSTEM_ZONE_ID);
        if (voucher.getStatus() != StatusEnum.ACTIVE) {
            throw new BadRequestException("VOUCHER_INACTIVE", "Mã voucher hiện đang tạm ngưng hoạt động.");
        }
        if (now.isAfter(voucher.getEndAt())) {
            throw new BadRequestException("VOUCHER_EXPIRED", "Mã voucher đã hết hạn sử dụng.");
        }
        if (voucher.getUsedCount() >= voucher.getTotalQuota()) {
            throw new ConflictException("VOUCHER_EXHAUSTED", "Mã voucher đã hết lượt sử dụng.");
        }

        UserVoucher existing = userVoucherRepository
                .findByUser_IdAndVoucher_VoucherId(user.getId(), voucher.getVoucherId())
                .orElse(null);
        if (existing != null) {
            return toWalletItemDto(existing, user.getId(), null, null, now);
        }

        UserVoucher saved = userVoucherRepository.save(UserVoucher.builder()
                .user(user)
                .voucher(voucher)
                .source(UserVoucherSourceEnum.CLAIMED)
                .savedAt(now)
                .build());
        return toWalletItemDto(saved, user.getId(), null, null, now);
    }

    @Transactional
    public GiftVoucherResponseDTO giftVoucherToUsers(
            String providerId, Long voucherId, GiftVoucherRequestDTO req) {
        UserAuthProvider auth = resolveAuth(providerId);
        Voucher voucher = voucherRepository.findById(voucherId)
                .filter(v -> !Boolean.TRUE.equals(v.getIsDeleted()))
                .orElseThrow(() -> new NotFoundException("Không tìm thấy voucher với ID: " + voucherId));

        authorizeVoucherManagement(auth, voucher);

        LocalDateTime now = LocalDateTime.now(BookingPolicyConstants.SYSTEM_ZONE_ID);
        if (voucher.getStatus() != StatusEnum.ACTIVE) {
            throw new BadRequestException("VOUCHER_INACTIVE", "Chỉ có thể tặng voucher đang hoạt động (ACTIVE).");
        }
        if (now.isAfter(voucher.getEndAt())) {
            throw new BadRequestException("VOUCHER_EXPIRED", "Không thể tặng voucher đã hết hạn sử dụng.");
        }

        List<User> targets;
        List<String> notFoundEmails = new ArrayList<>();
        if (req.getTargetType() == VoucherGiftTargetEnum.ALL_CUSTOMERS) {
            targets = userRepository.findByRoleAndIsDeletedFalse(UserRoleEnum.ROLE_CUSTOMER);
        } else if (req.getTargetType() == VoucherGiftTargetEnum.FAVORITED_CUSTOMERS) {
            targets = (voucher.getScope() == VoucherScopeEnum.ACCOMMODATION && voucher.getAccommodation() != null)
                    ? userRepository.findFavoritedCustomersByAccommodationId(voucher.getAccommodation().getAccommodationId())
                    : userRepository.findAllFavoritedCustomers();
        } else if (req.getTargetType() == VoucherGiftTargetEnum.PAST_GUESTS) {
            targets = (voucher.getScope() == VoucherScopeEnum.ACCOMMODATION && voucher.getAccommodation() != null)
                    ? userRepository.findPastGuestsByAccommodationId(
                            voucher.getAccommodation().getAccommodationId(), PAST_GUEST_STATUSES)
                    : userRepository.findAllPastGuests(PAST_GUEST_STATUSES);
        } else {
            List<String> rawEmails = req.getEmails();
            if (rawEmails == null || rawEmails.isEmpty()) {
                throw new BadRequestException("Vui lòng nhập ít nhất 1 địa chỉ email khách hàng.");
            }
            Set<String> normalizedEmails = rawEmails.stream()
                    .filter(e -> e != null && !e.isBlank())
                    .map(e -> e.trim().toLowerCase(Locale.ROOT))
                    .collect(Collectors.toCollection(LinkedHashSet::new));
            if (normalizedEmails.isEmpty()) {
                throw new BadRequestException("Vui lòng nhập ít nhất 1 địa chỉ email hợp lệ.");
            }
            targets = userRepository.findByEmailInIgnoreCaseAndIsDeletedFalse(normalizedEmails);
            Set<String> foundEmails = targets.stream()
                    .filter(u -> u.getEmail() != null)
                    .map(u -> u.getEmail().trim().toLowerCase(Locale.ROOT))
                    .collect(Collectors.toSet());
            for (String email : normalizedEmails) {
                if (!foundEmails.contains(email)) {
                    notFoundEmails.add(email);
                }
            }
        }

        int giftedCount = 0;
        int skipped = 0;
        String senderLabel = voucher.getScope() == VoucherScopeEnum.PLATFORM
                ? "VnTravel"
                : (voucher.getAccommodation() != null
                        ? voucher.getAccommodation().getAccommodationName()
                        : "Cơ sở lưu trú");
        String discountLabel = voucher.getDiscountType() == VoucherDiscountTypeEnum.PERCENTAGE
                ? voucher.getDiscountValue().stripTrailingZeros().toPlainString() + "%"
                : voucher.getDiscountValue().setScale(0, RoundingMode.HALF_UP).toPlainString() + " đ";

        for (User target : targets) {
            if (userVoucherRepository.existsByUser_IdAndVoucher_VoucherId(target.getId(), voucher.getVoucherId())) {
                skipped++;
                continue;
            }
            userVoucherRepository.save(UserVoucher.builder()
                    .user(target)
                    .voucher(voucher)
                    .source(UserVoucherSourceEnum.GIFTED)
                    .savedAt(now)
                    .build());
            giftedCount++;

            if (notificationService != null) {
                try {
                    notificationService.createAndDispatch(
                            target.getId(),
                            NotificationTypeEnum.SYSTEM,
                            "Bạn vừa nhận được mã giảm giá mới!",
                            senderLabel + " tặng bạn mã " + voucher.getCode() + " giảm " + discountLabel
                                    + ". Kiểm tra ngay trong Ví voucher của bạn.",
                            "VOUCHER",
                            voucher.getVoucherId());
                } catch (Exception ignored) {
                    // Không làm rollback giao dịch tặng voucher nếu lỗi push notification
                }
            }
        }

        return GiftVoucherResponseDTO.builder()
                .voucherCode(voucher.getCode())
                .totalTargets(targets.size())
                .giftedCount(giftedCount)
                .skippedAlreadyOwned(skipped)
                .notFoundEmails(notFoundEmails)
                .build();
    }

    private UserVoucherWalletItemDTO toWalletItemDto(
            UserVoucher uv, Long userId, Long accommodationId, BigDecimal orderAmount, LocalDateTime now) {
        Voucher v = uv.getVoucher();
        int remaining = Math.max(0, v.getTotalQuota() - v.getUsedCount());
        long userUsed = voucherUsageRepository.countByVoucher_VoucherIdAndUser_IdAndStatus(
                v.getVoucherId(), userId, VoucherUsageStatusEnum.APPLIED);

        String walletStatus;
        if (userUsed >= v.getMaxUsagePerUser()) {
            walletStatus = "USED";
        } else if (now.isAfter(v.getEndAt())) {
            walletStatus = "EXPIRED";
        } else if (v.getStatus() != StatusEnum.ACTIVE || remaining <= 0) {
            walletStatus = "INACTIVE";
        } else {
            walletStatus = "AVAILABLE";
        }

        boolean eligible = "AVAILABLE".equals(walletStatus);
        String reason = null;
        BigDecimal estimatedDiscount = null;

        if (!eligible) {
            reason = switch (walletStatus) {
                case "USED" -> "Bạn đã sử dụng hết lượt của mã này";
                case "EXPIRED" -> "Mã đã hết hạn sử dụng";
                default -> remaining <= 0 ? "Mã đã hết lượt sử dụng" : "Mã đang tạm ngưng";
            };
        } else if (now.isBefore(v.getStartAt())) {
            eligible = false;
            reason = "Chưa đến thời gian áp dụng";
        } else if (accommodationId != null && v.getScope() == VoucherScopeEnum.ACCOMMODATION) {
            Long vAccId = v.getAccommodation() != null ? v.getAccommodation().getAccommodationId() : null;
            if (vAccId == null || !vAccId.equals(accommodationId)) {
                eligible = false;
                reason = "Không áp dụng cho cơ sở lưu trú này";
            }
        }

        if (eligible && orderAmount != null) {
            if (orderAmount.compareTo(v.getMinOrderValue()) < 0) {
                eligible = false;
                reason = "Đơn tối thiểu " + v.getMinOrderValue().setScale(0, RoundingMode.HALF_UP) + " đ";
            } else {
                estimatedDiscount = calculateDiscount(v, orderAmount);
            }
        }

        return UserVoucherWalletItemDTO.builder()
                .userVoucherId(uv.getUserVoucherId())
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
                .userUsedCount(userUsed)
                .startAt(v.getStartAt())
                .endAt(v.getEndAt())
                .status(v.getStatus())
                .source(uv.getSource())
                .savedAt(uv.getSavedAt())
                .walletStatus(walletStatus)
                .eligibleForOrder(eligible)
                .ineligibleReason(reason)
                .estimatedDiscount(estimatedDiscount)
                .build();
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

    private void validateCustomCodeFormat(String normalizedCode) {
        if (normalizedCode.length() < 3 || normalizedCode.length() > 50) {
            throw new BadRequestException("Mã voucher phải từ 3 đến 50 ký tự.");
        }
        if (!normalizedCode.matches("^[A-Z0-9_-]+$")) {
            throw new BadRequestException("Mã voucher chỉ được chứa chữ in hoa không dấu, chữ số, dấu '-' hoặc '_'.");
        }
    }

    private String generateUniqueCode(VoucherScopeEnum scope, Accommodation accommodation) {
        String prefix = (scope == VoucherScopeEnum.ACCOMMODATION && accommodation != null)
                ? "HT" + accommodation.getAccommodationId() + "-"
                : "VNT-";
        for (int attempt = 0; attempt < 20; attempt++) {
            StringBuilder suffix = new StringBuilder(6);
            for (int i = 0; i < 6; i++) {
                suffix.append(AUTO_CODE_ALPHABET.charAt(CODE_RANDOM.nextInt(AUTO_CODE_ALPHABET.length())));
            }
            String candidate = prefix + suffix;
            if (!voucherRepository.existsByCodeIgnoreCase(candidate)) {
                return candidate;
            }
        }
        throw new ConflictException("VOUCHER_CODE_GENERATION_FAILED",
                "Không thể tạo mã voucher ngẫu nhiên lúc này. Vui lòng thử lại.");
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
