package com.example.hotelbooking.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.security.SecureRandom;
import java.text.NumberFormat;
import java.time.LocalDateTime;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import com.example.hotelbooking.config.MinioProperties;
import com.example.hotelbooking.dto.common.PagedResponse;
import com.example.hotelbooking.dto.wallet.CommissionSettingDTO;
import com.example.hotelbooking.dto.wallet.CreateWithdrawalRequestDTO;
import com.example.hotelbooking.dto.wallet.SendWithdrawalOtpRequestDTO;
import com.example.hotelbooking.dto.wallet.SendWithdrawalOtpResponseDTO;
import com.example.hotelbooking.dto.wallet.WalletDTO;
import com.example.hotelbooking.dto.wallet.WalletTransactionDTO;
import com.example.hotelbooking.dto.wallet.WithdrawalRequestDTO;
import com.example.hotelbooking.enums.AccommodationStaffRoleEnum;
import com.example.hotelbooking.enums.UserRoleEnum;
import com.example.hotelbooking.enums.VoucherScopeEnum;
import com.example.hotelbooking.enums.VoucherUsageStatusEnum;
import com.example.hotelbooking.enums.WalletDirectionEnum;
import com.example.hotelbooking.enums.WalletOwnerTypeEnum;
import com.example.hotelbooking.enums.WalletReferenceTypeEnum;
import com.example.hotelbooking.enums.WalletStatusEnum;
import com.example.hotelbooking.enums.WalletTransactionTypeEnum;
import com.example.hotelbooking.enums.WithdrawalStatusEnum;
import com.example.hotelbooking.exception.AccessDeniedException;
import com.example.hotelbooking.exception.BadRequestException;
import com.example.hotelbooking.exception.ConflictException;
import com.example.hotelbooking.exception.NotFoundException;
import com.example.hotelbooking.model.Accommodation;
import com.example.hotelbooking.model.AccommodationStaff;
import com.example.hotelbooking.model.Booking;
import com.example.hotelbooking.model.SystemSetting;
import com.example.hotelbooking.model.User;
import com.example.hotelbooking.model.UserAuthProvider;
import com.example.hotelbooking.model.VoucherUsage;
import com.example.hotelbooking.model.Wallet;
import com.example.hotelbooking.model.WalletTransaction;
import com.example.hotelbooking.model.WithdrawalRequest;
import com.example.hotelbooking.repository.AccommodationRepository;
import com.example.hotelbooking.repository.SystemSettingRepository;
import com.example.hotelbooking.repository.UserAuthProviderRepository;
import com.example.hotelbooking.repository.UserRepository;
import com.example.hotelbooking.repository.VoucherUsageRepository;
import com.example.hotelbooking.repository.WalletRepository;
import com.example.hotelbooking.repository.WalletTransactionRepository;
import com.example.hotelbooking.repository.WithdrawalRequestRepository;
import com.example.hotelbooking.security.AccommodationAccessValidator;
import com.example.hotelbooking.storage.StorageService;
import com.example.hotelbooking.util.BookingPolicyConstants;
import com.example.hotelbooking.util.EmailTemplateBuilder;

import lombok.RequiredArgsConstructor;

/**
 * Service quản trị Hệ thống Ví Nội Bộ (Customer, Accommodation & Platform),
 * Sổ cái bất biến Double-Entry Ledger, Escrow Settlement & Rút tiền 2 bước.
 */
@Service
@RequiredArgsConstructor
public class WalletService {

    private static final Logger log = LoggerFactory.getLogger(WalletService.class);

    public static final String SETTING_COMMISSION_KEY = "PLATFORM_COMMISSION_PERCENT";
    public static final BigDecimal DEFAULT_COMMISSION_PERCENT = new BigDecimal("10.00");
    public static final BigDecimal MIN_CUSTOMER_WITHDRAWAL = new BigDecimal("50000.00");
    public static final BigDecimal MIN_ACCOMMODATION_WITHDRAWAL = new BigDecimal("100000.00");
    public static final long PLATFORM_OWNER_ID = 0L;
    private static final long WITHDRAWAL_OTP_TTL_MINUTES = 5L;
    private static final long WITHDRAWAL_OTP_COOLDOWN_SECONDS = 60L;
    private static final long WITHDRAWAL_OTP_MAX_ATTEMPTS = 5L;
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final WalletRepository walletRepository;
    private final WalletTransactionRepository walletTransactionRepository;
    private final WithdrawalRequestRepository withdrawalRequestRepository;
    private final SystemSettingRepository systemSettingRepository;
    private final UserAuthProviderRepository userAuthProviderRepository;
    private final AccommodationRepository accommodationRepository;
    private final UserRepository userRepository;

    @Autowired(required = false)
    private AuditLogService auditLogService;

    @Autowired(required = false)
    private StorageService storageService;

    @Autowired(required = false)
    private VoucherUsageRepository voucherUsageRepository;

    @Autowired(required = false)
    private MinioProperties minioProperties;

    @Autowired(required = false)
    private StringRedisTemplate redisTemplate;

    @Autowired(required = false)
    private MailService mailService;

    // =========================================================================
    // 1. CẤU HÌNH HOA HỒNG SÀN ĐỘNG (ADMIN)
    // =========================================================================

    @Transactional(readOnly = true)
    public BigDecimal getPlatformCommissionPercent() {
        return systemSettingRepository.findById(SETTING_COMMISSION_KEY)
                .map(s -> {
                    try {
                        BigDecimal val = new BigDecimal(s.getSettingValue().trim()).setScale(2, RoundingMode.HALF_UP);
                        if (val.compareTo(BigDecimal.ZERO) < 0 || val.compareTo(new BigDecimal("50.00")) > 0) {
                            return DEFAULT_COMMISSION_PERCENT;
                        }
                        return val;
                    } catch (NumberFormatException ex) {
                        return DEFAULT_COMMISSION_PERCENT;
                    }
                })
                .orElse(DEFAULT_COMMISSION_PERCENT);
    }

    @Transactional(readOnly = true)
    public CommissionSettingDTO getCommissionSetting() {
        SystemSetting setting = systemSettingRepository.findById(SETTING_COMMISSION_KEY).orElse(null);
        return CommissionSettingDTO.builder()
                .commissionPercent(getPlatformCommissionPercent())
                .description(setting != null ? setting.getDescription()
                        : "Tỷ lệ phần trăm hoa hồng sàn khấu trừ khi quyết toán đơn đặt phòng trực tuyến (%)")
                .updatedBy(setting != null ? setting.getUpdatedBy() : null)
                .updatedAt(setting != null ? setting.getUpdatedAt() : null)
                .build();
    }

    @Transactional
    public CommissionSettingDTO updateCommissionSetting(String providerId, BigDecimal newPercent) {
        User admin = resolveUser(providerId);
        if (admin.getRole() != UserRoleEnum.ROLE_ADMIN) {
            throw new AccessDeniedException("Chỉ Quản trị viên sàn mới có quyền cấu hình hoa hồng.");
        }
        if (newPercent == null || newPercent.compareTo(BigDecimal.ZERO) < 0
                || newPercent.compareTo(new BigDecimal("50.00")) > 0) {
            throw new BadRequestException("Tỷ lệ hoa hồng sàn phải nằm trong khoảng từ 0% đến 50%.");
        }

        BigDecimal normalized = newPercent.setScale(2, RoundingMode.HALF_UP);
        BigDecimal oldPercent = getPlatformCommissionPercent();

        SystemSetting setting = systemSettingRepository.findById(SETTING_COMMISSION_KEY)
                .orElse(SystemSetting.builder()
                        .settingKey(SETTING_COMMISSION_KEY)
                        .description("Tỷ lệ phần trăm hoa hồng sàn khấu trừ khi quyết toán đơn đặt phòng trực tuyến (%)")
                        .build());
        setting.setSettingValue(normalized.toPlainString());
        setting.setUpdatedBy(admin.getId());
        SystemSetting saved = systemSettingRepository.save(setting);

        if (auditLogService != null) {
            auditLogService.record(admin.getId(), admin.getRole().name(), "UPDATE_COMMISSION_SETTING",
                    "SYSTEM_SETTING", SETTING_COMMISSION_KEY,
                    Map.of("commissionPercent", oldPercent),
                    Map.of("commissionPercent", normalized));
        }

        return CommissionSettingDTO.builder()
                .commissionPercent(normalized)
                .description(saved.getDescription())
                .updatedBy(saved.getUpdatedBy())
                .updatedAt(saved.getUpdatedAt())
                .build();
    }

    // =========================================================================
    // 2. ESCROW HOLD & SETTLEMENT (ĐƠN ONLINE -> VÍ CƠ SỞ)
    // =========================================================================

    @Transactional
    public void holdEscrowForOnlineBooking(Booking booking, BigDecimal paidAmount) {
        if (booking == null || booking.getBookingId() == null || paidAmount == null
                || paidAmount.compareTo(BigDecimal.ZERO) <= 0) {
            return;
        }
        if (booking.getRoom() == null || booking.getRoom().getRoomType() == null
                || booking.getRoom().getRoomType().getAccommodation() == null) {
            return;
        }

        String idempotencyKey = "ESCROW_HOLD_BOOKING_" + booking.getBookingId();
        if (walletTransactionRepository.existsByIdempotencyKey(idempotencyKey)) {
            return;
        }

        Long accommodationId = booking.getRoom().getRoomType().getAccommodation().getAccommodationId();
        BigDecimal amount = scale(paidAmount);

        Wallet accWallet = getOrCreateWalletForUpdate(WalletOwnerTypeEnum.ACCOMMODATION, accommodationId);
        BigDecimal before = scale(accWallet.getPendingBalance());
        BigDecimal after = before.add(amount);
        accWallet.setPendingBalance(after);
        walletRepository.save(accWallet);

        walletTransactionRepository.save(WalletTransaction.builder()
                .wallet(accWallet)
                .type(WalletTransactionTypeEnum.ESCROW_HOLD)
                .direction(WalletDirectionEnum.CREDIT)
                .amount(amount)
                .balanceBefore(before)
                .balanceAfter(after)
                .referenceType(WalletReferenceTypeEnum.BOOKING)
                .referenceId(booking.getBookingId())
                .idempotencyKey(idempotencyKey)
                .description("Tạm giữ doanh thu đơn đặt phòng #" + booking.getBookingId() + " (Escrow)")
                .build());
    }

    /**
     * Đơn đặt phòng tại quầy (Walk-in) thanh toán qua VNPay QR:
     * Miễn 0% hoa hồng sàn và cộng thẳng 100% vào available_balance Ví Cơ sở ngay sau khi IPN xác nhận.
     * (Đơn thanh toán tiền mặt CASH tuyệt đối không gọi hàm này).
     */
    @Transactional
    public void creditWalkInVnPayToAccommodationWallet(Booking booking, BigDecimal paidAmount) {
        if (booking == null || booking.getBookingId() == null || paidAmount == null
                || paidAmount.compareTo(BigDecimal.ZERO) <= 0) {
            return;
        }
        if (booking.getRoom() == null || booking.getRoom().getRoomType() == null
                || booking.getRoom().getRoomType().getAccommodation() == null) {
            return;
        }

        String idempotencyKey = "WALKIN_VNPAY_CREDIT_BOOKING_" + booking.getBookingId();
        if (walletTransactionRepository.existsByIdempotencyKey(idempotencyKey)) {
            return;
        }

        Long accommodationId = booking.getRoom().getRoomType().getAccommodation().getAccommodationId();
        BigDecimal amount = scale(paidAmount);

        Wallet accWallet = getOrCreateWalletForUpdate(WalletOwnerTypeEnum.ACCOMMODATION, accommodationId);
        BigDecimal before = scale(accWallet.getAvailableBalance());
        BigDecimal after = before.add(amount);
        accWallet.setAvailableBalance(after);
        walletRepository.save(accWallet);

        walletTransactionRepository.save(WalletTransaction.builder()
                .wallet(accWallet)
                .type(WalletTransactionTypeEnum.WALKIN_VNPAY_CREDIT)
                .direction(WalletDirectionEnum.CREDIT)
                .amount(amount)
                .balanceBefore(before)
                .balanceAfter(after)
                .referenceType(WalletReferenceTypeEnum.BOOKING)
                .referenceId(booking.getBookingId())
                .idempotencyKey(idempotencyKey)
                .description("Thu tiền tại quầy qua VNPay QR (miễn 0% hoa hồng) đơn #" + booking.getBookingId())
                .build());
    }

    @Transactional
    public void settleEscrowOnCheckout(Booking booking) {
        if (booking == null || booking.getBookingId() == null) {
            return;
        }
        if (booking.getRoom() == null || booking.getRoom().getRoomType() == null
                || booking.getRoom().getRoomType().getAccommodation() == null) {
            return;
        }

        String holdKey = "ESCROW_HOLD_BOOKING_" + booking.getBookingId();
        String releaseKey = "ESCROW_RELEASE_BOOKING_" + booking.getBookingId();
        if (!walletTransactionRepository.existsByIdempotencyKey(holdKey)
                || walletTransactionRepository.existsByIdempotencyKey(releaseKey)) {
            return;
        }

        Long accommodationId = booking.getRoom().getRoomType().getAccommodation().getAccommodationId();
        BigDecimal grossAmount = scale(BigDecimal.valueOf(booking.getFinalPrice()));
        if (grossAmount.compareTo(BigDecimal.ZERO) <= 0) {
            return;
        }

        Wallet accWallet = getOrCreateWalletForUpdate(WalletOwnerTypeEnum.ACCOMMODATION, accommodationId);
        BigDecimal currentPending = scale(accWallet.getPendingBalance());
        BigDecimal releaseGross = currentPending.min(grossAmount);
        if (releaseGross.compareTo(BigDecimal.ZERO) <= 0) {
            return;
        }

        BigDecimal platformSubsidy = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        String platformVoucherCode = null;
        if (voucherUsageRepository != null) {
            VoucherUsage appliedUsage = voucherUsageRepository
                    .findByBooking_BookingIdAndStatus(booking.getBookingId(), VoucherUsageStatusEnum.APPLIED)
                    .orElse(null);
            if (appliedUsage != null
                    && appliedUsage.getVoucher() != null
                    && appliedUsage.getVoucher().getScope() == VoucherScopeEnum.PLATFORM
                    && appliedUsage.getDiscountAmount() != null
                    && appliedUsage.getDiscountAmount().compareTo(BigDecimal.ZERO) > 0) {
                platformSubsidy = scale(appliedUsage.getDiscountAmount());
                platformVoucherCode = appliedUsage.getVoucher().getCode();
            }
        }

        // Hoa hồng sàn tính trên giá trị trước mã sàn (nếu dùng mã cơ sở thì platformSubsidy = 0, tính trên finalPrice)
        BigDecimal commissionBase = releaseGross.add(platformSubsidy);
        BigDecimal commissionPercent = getPlatformCommissionPercent();
        BigDecimal commissionAmount = commissionBase.multiply(commissionPercent)
                .divide(new BigDecimal("100"), 2, RoundingMode.HALF_UP);
        BigDecimal netAmount = commissionBase.subtract(commissionAmount);

        accWallet.setPendingBalance(currentPending.subtract(releaseGross));
        BigDecimal availBefore = scale(accWallet.getAvailableBalance());
        BigDecimal availAfterGross = availBefore.add(releaseGross);
        BigDecimal availAfterSubsidy = availAfterGross.add(platformSubsidy);
        BigDecimal availFinal = availBefore.add(netAmount);
        accWallet.setAvailableBalance(availFinal);
        walletRepository.save(accWallet);

        walletTransactionRepository.save(WalletTransaction.builder()
                .wallet(accWallet)
                .type(WalletTransactionTypeEnum.ESCROW_RELEASE)
                .direction(WalletDirectionEnum.CREDIT)
                .amount(releaseGross)
                .balanceBefore(availBefore)
                .balanceAfter(availAfterGross)
                .referenceType(WalletReferenceTypeEnum.BOOKING)
                .referenceId(booking.getBookingId())
                .idempotencyKey(releaseKey)
                .description("Quyết toán doanh thu sau trả phòng đơn #" + booking.getBookingId())
                .build());

        if (platformSubsidy.compareTo(BigDecimal.ZERO) > 0) {
            String subsidyDesc = platformVoucherCode != null
                    ? "Trợ giá mã khuyến mãi sàn (" + platformVoucherCode + ") đơn #" + booking.getBookingId()
                    : "Trợ giá mã khuyến mãi sàn đơn #" + booking.getBookingId();
            walletTransactionRepository.save(WalletTransaction.builder()
                    .wallet(accWallet)
                    .type(WalletTransactionTypeEnum.PLATFORM_SUBSIDY)
                    .direction(WalletDirectionEnum.CREDIT)
                    .amount(platformSubsidy)
                    .balanceBefore(availAfterGross)
                    .balanceAfter(availAfterSubsidy)
                    .referenceType(WalletReferenceTypeEnum.BOOKING)
                    .referenceId(booking.getBookingId())
                    .idempotencyKey("PLATFORM_SUBSIDY_BOOKING_" + booking.getBookingId())
                    .description(subsidyDesc)
                    .build());

            Wallet platformWallet = getOrCreateWalletForUpdate(WalletOwnerTypeEnum.PLATFORM, PLATFORM_OWNER_ID);
            BigDecimal platBeforeSub = scale(platformWallet.getAvailableBalance());
            BigDecimal platAfterSub = platBeforeSub.subtract(platformSubsidy);
            platformWallet.setAvailableBalance(platAfterSub);
            walletRepository.save(platformWallet);

            walletTransactionRepository.save(WalletTransaction.builder()
                    .wallet(platformWallet)
                    .type(WalletTransactionTypeEnum.PLATFORM_SUBSIDY)
                    .direction(WalletDirectionEnum.DEBIT)
                    .amount(platformSubsidy)
                    .balanceBefore(platBeforeSub)
                    .balanceAfter(platAfterSub)
                    .referenceType(WalletReferenceTypeEnum.BOOKING)
                    .referenceId(booking.getBookingId())
                    .idempotencyKey("PLATFORM_SUBSIDY_DEBIT_BOOKING_" + booking.getBookingId())
                    .description("Chi trợ giá mã sàn (" + platformVoucherCode + ") cho đơn #" + booking.getBookingId())
                    .build());
        }

        if (commissionAmount.compareTo(BigDecimal.ZERO) > 0) {
            walletTransactionRepository.save(WalletTransaction.builder()
                    .wallet(accWallet)
                    .type(WalletTransactionTypeEnum.COMMISSION_DEDUCT)
                    .direction(WalletDirectionEnum.DEBIT)
                    .amount(commissionAmount)
                    .balanceBefore(availAfterSubsidy)
                    .balanceAfter(availFinal)
                    .referenceType(WalletReferenceTypeEnum.BOOKING)
                    .referenceId(booking.getBookingId())
                    .idempotencyKey("COMMISSION_DEDUCT_BOOKING_" + booking.getBookingId())
                    .description("Khấu trừ hoa hồng sàn (" + commissionPercent.stripTrailingZeros().toPlainString()
                            + "%) đơn #" + booking.getBookingId())
                    .build());

            Wallet platformWallet = getOrCreateWalletForUpdate(WalletOwnerTypeEnum.PLATFORM, PLATFORM_OWNER_ID);
            BigDecimal platBefore = scale(platformWallet.getAvailableBalance());
            BigDecimal platAfter = platBefore.add(commissionAmount);
            platformWallet.setAvailableBalance(platAfter);
            walletRepository.save(platformWallet);

            walletTransactionRepository.save(WalletTransaction.builder()
                    .wallet(platformWallet)
                    .type(WalletTransactionTypeEnum.COMMISSION_DEDUCT)
                    .direction(WalletDirectionEnum.CREDIT)
                    .amount(commissionAmount)
                    .balanceBefore(platBefore)
                    .balanceAfter(platAfter)
                    .referenceType(WalletReferenceTypeEnum.BOOKING)
                    .referenceId(booking.getBookingId())
                    .idempotencyKey("PLATFORM_COMMISSION_BOOKING_" + booking.getBookingId())
                    .description("Thu hoa hồng sàn (" + commissionPercent.stripTrailingZeros().toPlainString()
                            + "%) từ đơn #" + booking.getBookingId())
                    .build());
        }
    }

    // =========================================================================
    // 3. HOÀN TIỀN TỨC THÌ VÀO VÍ KHÁCH HÀNG & THANH TOÁN BẰNG VÍ
    // =========================================================================

    @Transactional
    public void creditRefundToCustomerWallet(Booking booking, BigDecimal refundAmount, String reason,
            String idempotencyKey) {
        if (booking == null || booking.getUser() == null || refundAmount == null
                || refundAmount.compareTo(BigDecimal.ZERO) <= 0) {
            return;
        }
        String key = (idempotencyKey != null && !idempotencyKey.isBlank())
                ? idempotencyKey
                : "REFUND_CREDIT_BOOKING_" + booking.getBookingId();
        if (walletTransactionRepository.existsByIdempotencyKey(key)) {
            return;
        }

        BigDecimal amount = scale(refundAmount);
        Wallet customerWallet = getOrCreateWalletForUpdate(WalletOwnerTypeEnum.CUSTOMER, booking.getUser().getId());
        BigDecimal before = scale(customerWallet.getAvailableBalance());
        BigDecimal after = before.add(amount);
        customerWallet.setAvailableBalance(after);
        walletRepository.save(customerWallet);

        walletTransactionRepository.save(WalletTransaction.builder()
                .wallet(customerWallet)
                .type(WalletTransactionTypeEnum.REFUND_CREDIT)
                .direction(WalletDirectionEnum.CREDIT)
                .amount(amount)
                .balanceBefore(before)
                .balanceAfter(after)
                .referenceType(WalletReferenceTypeEnum.REFUND)
                .referenceId(booking.getBookingId())
                .idempotencyKey(key)
                .description("Hoàn tiền đơn #" + booking.getBookingId()
                        + (reason != null && !reason.isBlank() ? " — " + reason : ""))
                .build());

        // Giải phóng Escrow của Cơ sở nếu đơn đã từng tạm giữ trước đó
        releaseEscrowOnCancellation(booking, amount);
    }

    private void releaseEscrowOnCancellation(Booking booking, BigDecimal refundedToCustomer) {
        if (booking.getRoom() == null || booking.getRoom().getRoomType() == null
                || booking.getRoom().getRoomType().getAccommodation() == null) {
            return;
        }
        String holdKey = "ESCROW_HOLD_BOOKING_" + booking.getBookingId();
        String cancelReleaseKey = "ESCROW_RELEASE_BOOKING_" + booking.getBookingId();
        if (!walletTransactionRepository.existsByIdempotencyKey(holdKey)
                || walletTransactionRepository.existsByIdempotencyKey(cancelReleaseKey)) {
            return;
        }

        Long accommodationId = booking.getRoom().getRoomType().getAccommodation().getAccommodationId();
        Wallet accWallet = getOrCreateWalletForUpdate(WalletOwnerTypeEnum.ACCOMMODATION, accommodationId);
        BigDecimal gross = scale(BigDecimal.valueOf(booking.getFinalPrice()));
        BigDecimal heldToRelease = scale(accWallet.getPendingBalance()).min(gross);
        if (heldToRelease.compareTo(BigDecimal.ZERO) <= 0) {
            return;
        }

        accWallet.setPendingBalance(scale(accWallet.getPendingBalance()).subtract(heldToRelease));
        BigDecimal penaltyForHost = heldToRelease.subtract(refundedToCustomer).max(BigDecimal.ZERO);
        if (penaltyForHost.compareTo(BigDecimal.ZERO) > 0) {
            BigDecimal commissionPercent = getPlatformCommissionPercent();
            BigDecimal commission = penaltyForHost.multiply(commissionPercent)
                    .divide(new BigDecimal("100"), 2, RoundingMode.HALF_UP);
            BigDecimal netPenalty = penaltyForHost.subtract(commission);

            BigDecimal availBefore = scale(accWallet.getAvailableBalance());
            BigDecimal availAfter = availBefore.add(netPenalty);
            accWallet.setAvailableBalance(availAfter);
            walletRepository.save(accWallet);

            walletTransactionRepository.save(WalletTransaction.builder()
                    .wallet(accWallet)
                    .type(WalletTransactionTypeEnum.ESCROW_RELEASE)
                    .direction(WalletDirectionEnum.CREDIT)
                    .amount(netPenalty)
                    .balanceBefore(availBefore)
                    .balanceAfter(availAfter)
                    .referenceType(WalletReferenceTypeEnum.BOOKING)
                    .referenceId(booking.getBookingId())
                    .idempotencyKey(cancelReleaseKey)
                    .description("Giải ngân phí hủy phòng (sau hoa hồng) từ đơn #" + booking.getBookingId())
                    .build());
        } else {
            walletRepository.save(accWallet);
        }
    }

    /**
     * Trừ tiền từ Ví Khách hàng để thanh toán 100% giá đơn đặt phòng (khóa bi quan FOR UPDATE chống âm số dư).
     */
    @Transactional
    public void debitCustomerWalletForBooking(Long customerUserId, Booking booking, BigDecimal amountToPay) {
        if (customerUserId == null || booking == null || amountToPay == null
                || amountToPay.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BadRequestException("Thông tin thanh toán bằng ví không hợp lệ.");
        }

        String idempotencyKey = "WALLET_PAY_BOOKING_" + booking.getBookingId();
        if (walletTransactionRepository.existsByIdempotencyKey(idempotencyKey)) {
            return;
        }

        BigDecimal amount = scale(amountToPay);
        Wallet wallet = getOrCreateWalletForUpdate(WalletOwnerTypeEnum.CUSTOMER, customerUserId);
        if (wallet.getStatus() == WalletStatusEnum.FROZEN) {
            throw new ConflictException("WALLET_FROZEN", "Ví của bạn hiện đang bị tạm khóa.");
        }
        BigDecimal before = scale(wallet.getAvailableBalance());
        if (before.compareTo(amount) < 0) {
            throw new ConflictException("INSUFFICIENT_WALLET_BALANCE",
                    "Số dư ví khả dụng không đủ để thanh toán đơn đặt phòng này.");
        }

        BigDecimal after = before.subtract(amount);
        wallet.setAvailableBalance(after);
        walletRepository.save(wallet);

        walletTransactionRepository.save(WalletTransaction.builder()
                .wallet(wallet)
                .type(WalletTransactionTypeEnum.BOOKING_PAYMENT)
                .direction(WalletDirectionEnum.DEBIT)
                .amount(amount)
                .balanceBefore(before)
                .balanceAfter(after)
                .referenceType(WalletReferenceTypeEnum.BOOKING)
                .referenceId(booking.getBookingId())
                .idempotencyKey(idempotencyKey)
                .description("Thanh toán đơn đặt phòng #" + booking.getBookingId() + " bằng Ví nội bộ")
                .build());
    }

    // =========================================================================
    // 4. API TRUY VẤN VÍ & SỔ CÁI (CUSTOMER & ACCOMMODATION)
    // =========================================================================

    @Transactional
    public WalletDTO getCustomerWallet(String providerId) {
        User user = resolveUser(providerId);
        Wallet wallet = getOrCreateWallet(WalletOwnerTypeEnum.CUSTOMER, user.getId());
        return toWalletDto(wallet);
    }

    @Transactional(readOnly = true)
    public PagedResponse<WalletTransactionDTO> getCustomerTransactions(String providerId, int page, int size) {
        User user = resolveUser(providerId);
        Wallet wallet = walletRepository.findByOwnerTypeAndOwnerId(WalletOwnerTypeEnum.CUSTOMER, user.getId())
                .orElse(null);
        if (wallet == null) {
            return PagedResponse.from(Page.empty(PageRequest.of(Math.max(0, page), Math.min(Math.max(1, size), 50))));
        }
        Page<WalletTransaction> txPage = walletTransactionRepository.findByWallet_WalletIdOrderByCreatedAtDesc(
                wallet.getWalletId(), PageRequest.of(Math.max(0, page), Math.min(Math.max(1, size), 50)));
        return PagedResponse.from(txPage.map(this::toTxDto));
    }

    @Transactional
    public WalletDTO getAccommodationWallet(String providerId, Long accommodationId) {
        UserAuthProvider auth = resolveAuth(providerId);
        AccommodationAccessValidator.requireActiveManager(auth, accommodationId);
        Wallet wallet = getOrCreateWallet(WalletOwnerTypeEnum.ACCOMMODATION, accommodationId);
        return toWalletDto(wallet);
    }

    @Transactional(readOnly = true)
    public PagedResponse<WalletTransactionDTO> getAccommodationTransactions(
            String providerId, Long accommodationId, int page, int size) {
        UserAuthProvider auth = resolveAuth(providerId);
        AccommodationAccessValidator.requireActiveManager(auth, accommodationId);
        Wallet wallet = walletRepository.findByOwnerTypeAndOwnerId(WalletOwnerTypeEnum.ACCOMMODATION, accommodationId)
                .orElse(null);
        if (wallet == null) {
            return PagedResponse.from(Page.empty(PageRequest.of(Math.max(0, page), Math.min(Math.max(1, size), 50))));
        }
        Page<WalletTransaction> txPage = walletTransactionRepository.findByWallet_WalletIdOrderByCreatedAtDesc(
                wallet.getWalletId(), PageRequest.of(Math.max(0, page), Math.min(Math.max(1, size), 50)));
        return PagedResponse.from(txPage.map(this::toTxDto));
    }

    // =========================================================================
    // 5. RÚT TIỀN 2 BƯỚC (LOCK -> ADMIN APPROVE / REJECT)
    // =========================================================================

    @Transactional
    public WithdrawalRequestDTO createCustomerWithdrawal(String providerId, CreateWithdrawalRequestDTO req) {
        User user = resolveUser(providerId);
        BigDecimal amount = scale(req.getAmount());
        if (amount.compareTo(MIN_CUSTOMER_WITHDRAWAL) < 0) {
            throw new BadRequestException("Số tiền rút tối thiểu đối với khách hàng là 50.000 VNĐ.");
        }
        return executeCreateWithdrawal(WalletOwnerTypeEnum.CUSTOMER, user.getId(), user.getId(), req, amount);
    }

    /**
     * Gửi mã OTP 6 chữ số tới email chính chủ của tài khoản đang đăng nhập để xác nhận yêu cầu rút tiền.
     *
     * @param providerId định danh xác thực của người dùng hiện tại
     * @param req        ngữ cảnh giao dịch rút tiền (số tiền, ngân hàng, số tài khoản) để hiển thị trong email
     * @return thông tin email đã che và thời gian hiệu lực/chờ gửi lại của mã OTP
     */
    public SendWithdrawalOtpResponseDTO sendWithdrawalOtp(String providerId, SendWithdrawalOtpRequestDTO req) {
        UserAuthProvider auth = resolveAuth(providerId);
        User user = auth.getUser();
        String email = resolveUserEmail(user, auth);
        if (email == null || email.isBlank()) {
            throw new BadRequestException("Tài khoản chưa có địa chỉ email để nhận mã OTP xác nhận rút tiền.");
        }

        String otpKey = "otp:withdrawal::" + user.getId();
        String attemptsKey = "otp:withdrawal:attempts::" + user.getId();
        String cooldownKey = "otp:withdrawal:cooldown::" + user.getId();

        if (redisTemplate != null) {
            Boolean inCooldown = redisTemplate.hasKey(cooldownKey);
            if (Boolean.TRUE.equals(inCooldown)) {
                Long remaining = redisTemplate.getExpire(cooldownKey, TimeUnit.SECONDS);
                long waitSeconds = (remaining != null && remaining > 0) ? remaining : WITHDRAWAL_OTP_COOLDOWN_SECONDS;
                throw new BadRequestException("Vui lòng đợi " + waitSeconds + " giây trước khi yêu cầu gửi lại mã OTP.");
            }
        }

        String otp = String.format("%06d", SECURE_RANDOM.nextInt(1_000_000));

        if (redisTemplate != null) {
            redisTemplate.delete(attemptsKey);
            redisTemplate.opsForValue().set(otpKey, otp, WITHDRAWAL_OTP_TTL_MINUTES, TimeUnit.MINUTES);
            redisTemplate.opsForValue().set(cooldownKey, "1", WITHDRAWAL_OTP_COOLDOWN_SECONDS, TimeUnit.SECONDS);
        }

        String amountFormatted = null;
        if (req != null && req.getAmount() != null && req.getAmount().compareTo(BigDecimal.ZERO) > 0) {
            NumberFormat nf = NumberFormat.getNumberInstance(Locale.of("vi", "VN"));
            nf.setMaximumFractionDigits(0);
            amountFormatted = nf.format(req.getAmount()) + " ₫";
        }
        String bankName = req != null ? req.getBankName() : null;
        String maskedAccount = req != null ? maskBankAccount(req.getBankAccountNumber()) : null;
        String holderName = req != null ? req.getBankAccountName() : null;

        if (mailService != null) {
            String html = EmailTemplateBuilder.buildWithdrawalOtpHtml(
                    otp,
                    (int) WITHDRAWAL_OTP_TTL_MINUTES,
                    amountFormatted,
                    bankName,
                    maskedAccount,
                    holderName);
            mailService.sendHtmlEmail(email, "VnTravel - Mã OTP xác nhận yêu cầu rút tiền", html);
        } else {
            log.warn("MailService không khả dụng, bỏ qua gửi email OTP rút tiền cho userId={}", user.getId());
        }

        return SendWithdrawalOtpResponseDTO.builder()
                .maskedEmail(maskEmail(email))
                .ttlSeconds(WITHDRAWAL_OTP_TTL_MINUTES * 60L)
                .cooldownSeconds(WITHDRAWAL_OTP_COOLDOWN_SECONDS)
                .build();
    }

    private void verifyAndConsumeWithdrawalOtp(Long userId, String otp) {
        if (redisTemplate == null) {
            return;
        }
        if (otp == null || !otp.trim().matches("^\\d{6}$")) {
            throw new BadRequestException("Vui lòng nhập mã OTP xác nhận gồm 6 chữ số.");
        }
        String otpKey = "otp:withdrawal::" + userId;
        String attemptsKey = "otp:withdrawal:attempts::" + userId;

        String cachedOtp = redisTemplate.opsForValue().get(otpKey);
        if (cachedOtp == null) {
            throw new BadRequestException("Mã OTP đã hết hạn hoặc chưa được gửi. Vui lòng yêu cầu gửi lại mã mới.");
        }

        if (!cachedOtp.equals(otp.trim())) {
            Long attempts = redisTemplate.opsForValue().increment(attemptsKey);
            if (attempts != null && attempts == 1L) {
                redisTemplate.expire(attemptsKey, WITHDRAWAL_OTP_TTL_MINUTES, TimeUnit.MINUTES);
            }
            if (attempts != null && attempts >= WITHDRAWAL_OTP_MAX_ATTEMPTS) {
                redisTemplate.delete(otpKey);
                redisTemplate.delete(attemptsKey);
                throw new BadRequestException("Bạn đã nhập sai mã OTP quá 5 lần. Vui lòng yêu cầu gửi lại mã mới.");
            }
            throw new BadRequestException("Mã OTP không chính xác. Vui lòng kiểm tra lại.");
        }

        redisTemplate.delete(otpKey);
        redisTemplate.delete(attemptsKey);
    }

    private String resolveUserEmail(User user, UserAuthProvider auth) {
        if (user != null && user.getEmail() != null && !user.getEmail().isBlank()) {
            return user.getEmail().trim();
        }
        if (auth != null && auth.getProviderUserId() != null && auth.getProviderUserId().contains("@")) {
            return auth.getProviderUserId().trim();
        }
        return null;
    }

    private String maskEmail(String email) {
        if (email == null || !email.contains("@")) {
            return "***";
        }
        String[] parts = email.split("@", 2);
        String local = parts[0];
        String domain = parts[1];
        if (local.length() <= 2) {
            return local.charAt(0) + "***@" + domain;
        }
        return local.substring(0, 2) + "***" + local.charAt(local.length() - 1) + "@" + domain;
    }

    private String maskBankAccount(String accountNumber) {
        if (accountNumber == null || accountNumber.isBlank()) {
            return null;
        }
        String clean = accountNumber.trim();
        if (clean.length() <= 4) {
            return "****" + clean;
        }
        return "****" + clean.substring(clean.length() - 4);
    }

    @Transactional
    public WithdrawalRequestDTO createAccommodationWithdrawal(
            String providerId, Long accommodationId, CreateWithdrawalRequestDTO req) {
        UserAuthProvider auth = resolveAuth(providerId);
        User user = auth.getUser();
        // Phân quyền chặt: chỉ Chủ khách sạn (ROLE_HOST) hoặc Admin mới được tạo yêu cầu rút tiền cơ sở
        if (user.getRole() != UserRoleEnum.ROLE_ADMIN) {
            AccommodationAccessValidator.requireActiveManager(auth, accommodationId);
            if (user.getRole() != UserRoleEnum.ROLE_HOST) {
                throw new AccessDeniedException(
                        "Chỉ Chủ khách sạn mới có quyền tạo yêu cầu rút tiền từ ví cơ sở lưu trú.");
            }
        }

        BigDecimal amount = scale(req.getAmount());
        if (amount.compareTo(MIN_ACCOMMODATION_WITHDRAWAL) < 0) {
            throw new BadRequestException("Số tiền rút tối thiểu đối với cơ sở lưu trú là 100.000 VNĐ.");
        }

        verifyAndConsumeWithdrawalOtp(user.getId(), req.getOtp());

        return executeCreateWithdrawal(WalletOwnerTypeEnum.ACCOMMODATION, accommodationId, user.getId(), req, amount);
    }

    private WithdrawalRequestDTO executeCreateWithdrawal(
            WalletOwnerTypeEnum ownerType, Long ownerId, Long requestedByUserId,
            CreateWithdrawalRequestDTO req, BigDecimal amount) {
        Wallet wallet = getOrCreateWalletForUpdate(ownerType, ownerId);
        if (wallet.getStatus() == WalletStatusEnum.FROZEN) {
            throw new ConflictException("WALLET_FROZEN", "Ví đang bị tạm khóa, không thể thực hiện rút tiền.");
        }
        BigDecimal availBefore = scale(wallet.getAvailableBalance());
        if (availBefore.compareTo(amount) < 0) {
            throw new ConflictException("INSUFFICIENT_WALLET_BALANCE",
                    "Số dư khả dụng trong ví không đủ để tạo yêu cầu rút tiền.");
        }

        BigDecimal availAfter = availBefore.subtract(amount);
        wallet.setAvailableBalance(availAfter);
        wallet.setLockedBalance(scale(wallet.getLockedBalance()).add(amount));
        walletRepository.save(wallet);

        WithdrawalRequest saved = withdrawalRequestRepository.save(WithdrawalRequest.builder()
                .wallet(wallet)
                .requestedByUserId(requestedByUserId)
                .amount(amount)
                .bankName(req.getBankName().trim())
                .bankAccountNumber(req.getBankAccountNumber().trim())
                .bankAccountName(req.getBankAccountName().trim())
                .status(WithdrawalStatusEnum.PENDING)
                .build());

        walletTransactionRepository.save(WalletTransaction.builder()
                .wallet(wallet)
                .type(WalletTransactionTypeEnum.WITHDRAWAL_LOCK)
                .direction(WalletDirectionEnum.DEBIT)
                .amount(amount)
                .balanceBefore(availBefore)
                .balanceAfter(availAfter)
                .referenceType(WalletReferenceTypeEnum.WITHDRAWAL)
                .referenceId(saved.getWithdrawalId())
                .idempotencyKey("WITHDRAWAL_LOCK_" + saved.getWithdrawalId())
                .description("Tạm khóa số dư cho yêu cầu rút tiền #" + saved.getWithdrawalId()
                        + " về " + saved.getBankName())
                .build());

        return toWithdrawalDto(saved);
    }

    @Transactional(readOnly = true)
    public PagedResponse<WithdrawalRequestDTO> listCustomerWithdrawals(String providerId, int page, int size) {
        User user = resolveUser(providerId);
        Wallet wallet = walletRepository.findByOwnerTypeAndOwnerId(WalletOwnerTypeEnum.CUSTOMER, user.getId())
                .orElse(null);
        if (wallet == null) {
            return PagedResponse.from(Page.empty(PageRequest.of(Math.max(0, page), Math.min(Math.max(1, size), 50))));
        }
        Page<WithdrawalRequest> reqPage = withdrawalRequestRepository.findByWallet_WalletIdOrderByCreatedAtDesc(
                wallet.getWalletId(), PageRequest.of(Math.max(0, page), Math.min(Math.max(1, size), 50)));
        return PagedResponse.from(reqPage.map(this::toWithdrawalDto));
    }

    @Transactional(readOnly = true)
    public PagedResponse<WithdrawalRequestDTO> listAccommodationWithdrawals(
            String providerId, Long accommodationId, int page, int size) {
        UserAuthProvider auth = resolveAuth(providerId);
        AccommodationAccessValidator.requireActiveManager(auth, accommodationId);
        Wallet wallet = walletRepository.findByOwnerTypeAndOwnerId(WalletOwnerTypeEnum.ACCOMMODATION, accommodationId)
                .orElse(null);
        if (wallet == null) {
            return PagedResponse.from(Page.empty(PageRequest.of(Math.max(0, page), Math.min(Math.max(1, size), 50))));
        }
        Page<WithdrawalRequest> reqPage = withdrawalRequestRepository.findByWallet_WalletIdOrderByCreatedAtDesc(
                wallet.getWalletId(), PageRequest.of(Math.max(0, page), Math.min(Math.max(1, size), 50)));
        return PagedResponse.from(reqPage.map(this::toWithdrawalDto));
    }

    @Transactional(readOnly = true)
    public PagedResponse<WithdrawalRequestDTO> listAdminWithdrawals(
            String providerId, WithdrawalStatusEnum status, int page, int size) {
        User admin = resolveUser(providerId);
        if (admin.getRole() != UserRoleEnum.ROLE_ADMIN) {
            throw new AccessDeniedException("Chỉ Quản trị viên sàn mới có quyền xem danh sách rút tiền toàn sàn.");
        }
        PageRequest pageable = PageRequest.of(Math.max(0, page), Math.min(Math.max(1, size), 50));
        Page<WithdrawalRequest> reqPage = (status != null)
                ? withdrawalRequestRepository.findByStatusOrderByCreatedAtDesc(status, pageable)
                : withdrawalRequestRepository.findAllByOrderByCreatedAtDesc(pageable);
        return PagedResponse.from(reqPage.map(this::toWithdrawalDto));
    }

    @Transactional
    public WithdrawalRequestDTO approveWithdrawal(
            String providerId, Long withdrawalId, String adminNote, MultipartFile proofImage) {
        User admin = resolveUser(providerId);
        if (admin.getRole() != UserRoleEnum.ROLE_ADMIN) {
            throw new AccessDeniedException("Chỉ Quản trị viên sàn mới có quyền phê duyệt rút tiền.");
        }

        WithdrawalRequest req = withdrawalRequestRepository.findByIdForUpdate(withdrawalId)
                .orElseThrow(() -> new NotFoundException("Không tìm thấy yêu cầu rút tiền #" + withdrawalId));
        if (req.getStatus() != WithdrawalStatusEnum.PENDING) {
            throw new ConflictException("INVALID_STATE_TRANSITION", "Yêu cầu rút tiền này đã được xử lý trước đó.");
        }

        Wallet wallet = walletRepository.findByIdForUpdate(req.getWallet().getWalletId())
                .orElseThrow(() -> new NotFoundException("Không tìm thấy ví liên kết."));

        BigDecimal amount = scale(req.getAmount());
        BigDecimal lockedBefore = scale(wallet.getLockedBalance());
        if (lockedBefore.compareTo(amount) < 0) {
            throw new ConflictException("INVALID_WALLET_STATE", "Số dư tạm khóa không khớp với yêu cầu rút tiền.");
        }

        String proofUrl = uploadProofImageIfPresent(withdrawalId, proofImage);

        wallet.setLockedBalance(lockedBefore.subtract(amount));
        walletRepository.save(wallet);

        req.setStatus(WithdrawalStatusEnum.APPROVED);
        req.setAdminNote(adminNote != null ? adminNote.trim() : null);
        if (proofUrl != null) {
            req.setProofImageUrl(proofUrl);
        }
        req.setProcessedBy(admin.getId());
        req.setProcessedAt(LocalDateTime.now(BookingPolicyConstants.SYSTEM_ZONE_ID));
        WithdrawalRequest saved = withdrawalRequestRepository.save(req);

        walletTransactionRepository.save(WalletTransaction.builder()
                .wallet(wallet)
                .type(WalletTransactionTypeEnum.WITHDRAWAL_COMPLETE)
                .direction(WalletDirectionEnum.DEBIT)
                .amount(amount)
                .balanceBefore(lockedBefore)
                .balanceAfter(lockedBefore.subtract(amount))
                .referenceType(WalletReferenceTypeEnum.WITHDRAWAL)
                .referenceId(saved.getWithdrawalId())
                .idempotencyKey("WITHDRAWAL_COMPLETE_" + saved.getWithdrawalId())
                .description("Hoàn tất chuyển khoản yêu cầu rút tiền #" + saved.getWithdrawalId())
                .build());

        if (auditLogService != null) {
            auditLogService.record(admin.getId(), admin.getRole().name(), "APPROVE_WITHDRAWAL",
                    "WITHDRAWAL", String.valueOf(withdrawalId),
                    Map.of("status", WithdrawalStatusEnum.PENDING.name()),
                    Map.of("status", WithdrawalStatusEnum.APPROVED.name(), "amount", amount));
        }

        return toWithdrawalDto(saved);
    }

    @Transactional
    public WithdrawalRequestDTO rejectWithdrawal(String providerId, Long withdrawalId, String adminNote) {
        User admin = resolveUser(providerId);
        if (admin.getRole() != UserRoleEnum.ROLE_ADMIN) {
            throw new AccessDeniedException("Chỉ Quản trị viên sàn mới có quyền từ chối rút tiền.");
        }
        if (adminNote == null || adminNote.isBlank()) {
            throw new BadRequestException("Vui lòng nhập lý do từ chối yêu cầu rút tiền.");
        }

        WithdrawalRequest req = withdrawalRequestRepository.findByIdForUpdate(withdrawalId)
                .orElseThrow(() -> new NotFoundException("Không tìm thấy yêu cầu rút tiền #" + withdrawalId));
        if (req.getStatus() != WithdrawalStatusEnum.PENDING) {
            throw new ConflictException("INVALID_STATE_TRANSITION", "Yêu cầu rút tiền này đã được xử lý trước đó.");
        }

        Wallet wallet = walletRepository.findByIdForUpdate(req.getWallet().getWalletId())
                .orElseThrow(() -> new NotFoundException("Không tìm thấy ví liên kết."));

        BigDecimal amount = scale(req.getAmount());
        BigDecimal lockedBefore = scale(wallet.getLockedBalance());
        BigDecimal availBefore = scale(wallet.getAvailableBalance());
        BigDecimal availAfter = availBefore.add(amount);

        wallet.setLockedBalance(lockedBefore.subtract(amount).max(BigDecimal.ZERO));
        wallet.setAvailableBalance(availAfter);
        walletRepository.save(wallet);

        req.setStatus(WithdrawalStatusEnum.REJECTED);
        req.setAdminNote(adminNote.trim());
        req.setProcessedBy(admin.getId());
        req.setProcessedAt(LocalDateTime.now(BookingPolicyConstants.SYSTEM_ZONE_ID));
        WithdrawalRequest saved = withdrawalRequestRepository.save(req);

        walletTransactionRepository.save(WalletTransaction.builder()
                .wallet(wallet)
                .type(WalletTransactionTypeEnum.WITHDRAWAL_REJECT_UNLOCK)
                .direction(WalletDirectionEnum.CREDIT)
                .amount(amount)
                .balanceBefore(availBefore)
                .balanceAfter(availAfter)
                .referenceType(WalletReferenceTypeEnum.WITHDRAWAL)
                .referenceId(saved.getWithdrawalId())
                .idempotencyKey("WITHDRAWAL_REJECT_" + saved.getWithdrawalId())
                .description("Hoàn lại số dư do từ chối yêu cầu rút tiền #" + saved.getWithdrawalId()
                        + ": " + adminNote.trim())
                .build());

        if (auditLogService != null) {
            auditLogService.record(admin.getId(), admin.getRole().name(), "REJECT_WITHDRAWAL",
                    "WITHDRAWAL", String.valueOf(withdrawalId),
                    Map.of("status", WithdrawalStatusEnum.PENDING.name()),
                    Map.of("status", WithdrawalStatusEnum.REJECTED.name(), "reason", adminNote.trim()));
        }

        return toWithdrawalDto(saved);
    }

    // =========================================================================
    // HELPERS
    // =========================================================================

    public Wallet getOrCreateWallet(WalletOwnerTypeEnum ownerType, Long ownerId) {
        return walletRepository.findByOwnerTypeAndOwnerId(ownerType, ownerId)
                .orElseGet(() -> createWalletSafely(ownerType, ownerId));
    }

    public Wallet getOrCreateWalletForUpdate(WalletOwnerTypeEnum ownerType, Long ownerId) {
        return walletRepository.findByOwnerTypeAndOwnerIdForUpdate(ownerType, ownerId)
                .orElseGet(() -> {
                    createWalletSafely(ownerType, ownerId);
                    return walletRepository.findByOwnerTypeAndOwnerIdForUpdate(ownerType, ownerId)
                            .orElseThrow(() -> new IllegalStateException("Không thể khóa ví vừa tạo."));
                });
    }

    private Wallet createWalletSafely(WalletOwnerTypeEnum ownerType, Long ownerId) {
        try {
            return walletRepository.saveAndFlush(Wallet.builder()
                    .ownerType(ownerType)
                    .ownerId(ownerId)
                    .availableBalance(BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP))
                    .pendingBalance(BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP))
                    .lockedBalance(BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP))
                    .currency("VND")
                    .status(WalletStatusEnum.ACTIVE)
                    .build());
        } catch (DataIntegrityViolationException ex) {
            log.debug("Ví {}/{} đã được tạo đồng thời bởi luồng khác.", ownerType, ownerId);
            return walletRepository.findByOwnerTypeAndOwnerId(ownerType, ownerId)
                    .orElseThrow(() -> ex);
        }
    }

    private String uploadProofImageIfPresent(Long withdrawalId, MultipartFile file) {
        if (file == null || file.isEmpty() || storageService == null || minioProperties == null) {
            return null;
        }
        try {
            String original = file.getOriginalFilename() != null ? file.getOriginalFilename() : "proof.png";
            String ext = original.contains(".") ? original.substring(original.lastIndexOf('.')) : ".png";
            String objectPath = "withdrawals/" + withdrawalId + "_" + UUID.randomUUID().toString().substring(0, 8) + ext;
            String bucket = minioProperties.getBucket().getPublicBucket();
            String objectKey = storageService.upload(
                    bucket, objectPath, file.getInputStream(), file.getSize(),
                    file.getContentType() != null ? file.getContentType() : "image/png");
            return storageService.resolvePublicUrl(objectKey);
        } catch (Exception ex) {
            log.error("Lỗi upload ảnh chứng từ rút tiền #{}: {}", withdrawalId, ex.getMessage());
            throw new BadRequestException("Không thể tải lên ảnh chứng từ chuyển khoản. Vui lòng thử lại.");
        }
    }

    private UserAuthProvider resolveAuth(String providerId) {
        return userAuthProviderRepository.findByProviderUserId(providerId)
                .orElseThrow(() -> new NotFoundException("User auth provider not found"));
    }

    private User resolveUser(String providerId) {
        return resolveAuth(providerId).getUser();
    }

    private BigDecimal scale(BigDecimal val) {
        return (val != null ? val : BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
    }

    private WalletDTO toWalletDto(Wallet w) {
        return WalletDTO.builder()
                .walletId(w.getWalletId())
                .ownerType(w.getOwnerType().name())
                .ownerId(w.getOwnerId())
                .availableBalance(scale(w.getAvailableBalance()))
                .pendingBalance(scale(w.getPendingBalance()))
                .lockedBalance(scale(w.getLockedBalance()))
                .currency(w.getCurrency())
                .status(w.getStatus().name())
                .platformCommissionPercent(getPlatformCommissionPercent())
                .updatedAt(w.getUpdatedAt())
                .build();
    }

    private WalletTransactionDTO toTxDto(WalletTransaction tx) {
        return WalletTransactionDTO.builder()
                .transactionId(tx.getTransactionId())
                .walletId(tx.getWallet().getWalletId())
                .type(tx.getType().name())
                .direction(tx.getDirection().name())
                .amount(scale(tx.getAmount()))
                .balanceBefore(scale(tx.getBalanceBefore()))
                .balanceAfter(scale(tx.getBalanceAfter()))
                .referenceType(tx.getReferenceType().name())
                .referenceId(tx.getReferenceId())
                .description(tx.getDescription())
                .createdAt(tx.getCreatedAt())
                .build();
    }

    private WithdrawalRequestDTO toWithdrawalDto(WithdrawalRequest r) {
        Wallet w = r.getWallet();
        String ownerName = resolveOwnerName(w.getOwnerType(), w.getOwnerId());
        String resolvedProof = (r.getProofImageUrl() != null && storageService != null)
                ? storageService.resolvePublicUrl(r.getProofImageUrl())
                : r.getProofImageUrl();
        return WithdrawalRequestDTO.builder()
                .withdrawalId(r.getWithdrawalId())
                .walletId(w.getWalletId())
                .ownerType(w.getOwnerType().name())
                .ownerId(w.getOwnerId())
                .ownerName(ownerName)
                .requestedByUserId(r.getRequestedByUserId())
                .amount(scale(r.getAmount()))
                .bankName(r.getBankName())
                .bankAccountNumber(r.getBankAccountNumber())
                .bankAccountName(r.getBankAccountName())
                .status(r.getStatus().name())
                .adminNote(r.getAdminNote())
                .proofImageUrl(resolvedProof)
                .processedBy(r.getProcessedBy())
                .processedAt(r.getProcessedAt())
                .createdAt(r.getCreatedAt())
                .build();
    }

    private String resolveOwnerName(WalletOwnerTypeEnum ownerType, Long ownerId) {
        if (ownerType == WalletOwnerTypeEnum.ACCOMMODATION) {
            return accommodationRepository.findById(ownerId)
                    .map(Accommodation::getAccommodationName)
                    .orElse("Cơ sở #" + ownerId);
        }
        if (ownerType == WalletOwnerTypeEnum.CUSTOMER) {
            return userRepository.findById(ownerId)
                    .map(User::getName)
                    .orElse("Khách hàng #" + ownerId);
        }
        return "Sàn Hotel Booking";
    }
}
