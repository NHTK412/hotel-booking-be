package com.example.hotelbooking.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.List;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.hotelbooking.dto.booking.BookingDetailDTO;
import com.example.hotelbooking.dto.refund.CancelBookingRequestDTO;
import com.example.hotelbooking.dto.refund.CancelPreviewResponseDTO;
import com.example.hotelbooking.dto.refund.RefundResponseDTO;
import com.example.hotelbooking.enums.BookingStatusEnum;
import com.example.hotelbooking.enums.PaymentStatusEnum;
import com.example.hotelbooking.enums.RefundStatusEnum;
import com.example.hotelbooking.enums.UserRoleEnum;
import com.example.hotelbooking.event.BookingCanceledEvent;
import com.example.hotelbooking.event.RefundCompletedEvent;
import com.example.hotelbooking.event.RefundRequestedEvent;
import com.example.hotelbooking.exception.AccessDeniedException;
import com.example.hotelbooking.exception.BadRequestException;
import com.example.hotelbooking.exception.ConflictException;
import com.example.hotelbooking.exception.NotFoundException;
import com.example.hotelbooking.model.Booking;
import com.example.hotelbooking.model.Payment;
import com.example.hotelbooking.model.Refund;
import com.example.hotelbooking.model.User;
import com.example.hotelbooking.model.UserAuthProvider;
import com.example.hotelbooking.policy.TieredRefundPolicy;
import com.example.hotelbooking.policy.TieredRefundPolicy.RefundCalculation;
import com.example.hotelbooking.repository.BookingRepository;
import com.example.hotelbooking.repository.PaymentRepository;
import com.example.hotelbooking.repository.RefundRepository;
import com.example.hotelbooking.repository.UserAuthProviderRepository;
import com.example.hotelbooking.security.AccommodationAccessValidator;
import com.example.hotelbooking.statemachine.BookingStateMachine;
import com.example.hotelbooking.statemachine.PaymentStateMachine;
import com.example.hotelbooking.util.BookingPolicyConstants;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class RefundService {

    private final BookingRepository bookingRepository;
    private final PaymentRepository paymentRepository;
    private final RefundRepository refundRepository;
    private final UserAuthProviderRepository userAuthProviderRepository;
    private final TieredRefundPolicy tieredRefundPolicy;
    private final ApplicationEventPublisher eventPublisher;
    private final VoucherService voucherService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private AuditLogService auditLogService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private WalletService walletService;

    @Transactional(readOnly = true)
    public CancelPreviewResponseDTO previewCancel(String providerId, Long bookingId) {
        User user = resolveUser(providerId);
        Booking booking = findBookingOrThrow(bookingId);
        if (booking.getUser() == null || !booking.getUser().getId().equals(user.getId())) {
            throw new AccessDeniedException("Bạn không có quyền xem thông tin hủy của đơn đặt phòng này.");
        }

        BigDecimal paidAmount = resolvePaidAmount(booking);
        RefundCalculation calc = tieredRefundPolicy.calculate(
                booking.getStatus(),
                paidAmount,
                booking.getCheckInAt(),
                LocalDateTime.now(BookingPolicyConstants.SYSTEM_ZONE_ID),
                false);

        return CancelPreviewResponseDTO.builder()
                .bookingId(booking.getBookingId())
                .currentStatus(booking.getStatus())
                .refundPercent(calc.refundPercent())
                .refundAmount(calc.refundAmount())
                .requiresZeroRefundConfirmation(calc.requiresZeroRefundConfirmation())
                .policyDescription(calc.policyDescription())
                .build();
    }

    @Transactional
    public BookingDetailDTO cancelBookingByCustomer(
            String providerId, Long bookingId, CancelBookingRequestDTO request) {
        User user = resolveUser(providerId);
        Booking booking = findBookingOrThrow(bookingId);
        if (booking.getUser() == null || !booking.getUser().getId().equals(user.getId())) {
            throw new AccessDeniedException("Booking not found for the customer");
        }

        BookingStateMachine.validateTransition(booking.getStatus(), BookingStatusEnum.CANCELED);

        BigDecimal paidAmount = resolvePaidAmount(booking);
        RefundCalculation calc = tieredRefundPolicy.calculate(
                booking.getStatus(),
                paidAmount,
                booking.getCheckInAt(),
                LocalDateTime.now(BookingPolicyConstants.SYSTEM_ZONE_ID),
                false);

        if (calc.requiresZeroRefundConfirmation()
                && request != null
                && Boolean.FALSE.equals(request.getConfirmZeroRefund())) {
            throw new BadRequestException("CONFIRMATION_REQUIRED",
                    "Hủy phòng dưới 24 giờ sẽ không được hoàn tiền (0%). Vui lòng xác nhận đồng ý mất phí để tiếp tục.");
        }

        String reason = (request != null && request.getReason() != null && !request.getReason().isBlank())
                ? request.getReason().trim()
                : calc.policyDescription();

        return executeCancellation(booking, false, calc, reason);
    }

    @Transactional
    public BookingDetailDTO cancelBookingByHost(String providerId, Long bookingId, String reason) {
        if (reason == null || reason.isBlank()) {
            throw new BadRequestException("Lý do hủy đơn bắt buộc phải nhập khi Chủ khách sạn/Admin hủy phòng.");
        }
        UserAuthProvider authProvider = userAuthProviderRepository.findByProviderUserId(providerId)
                .orElseThrow(() -> new NotFoundException("User auth provider not found"));
        Booking booking = findBookingOrThrow(bookingId);

        Long accommodationId = booking.getRoom().getRoomType().getAccommodation().getAccommodationId();
        AccommodationAccessValidator.requireActiveManager(authProvider, accommodationId);

        BookingStateMachine.validateTransition(booking.getStatus(), BookingStatusEnum.CANCELED);

        BigDecimal paidAmount = resolvePaidAmount(booking);
        RefundCalculation calc = tieredRefundPolicy.calculate(
                booking.getStatus(),
                paidAmount,
                booking.getCheckInAt(),
                LocalDateTime.now(BookingPolicyConstants.SYSTEM_ZONE_ID),
                true);

        return executeCancellation(booking, true, calc, reason.trim());
    }

    @Transactional
    public RefundResponseDTO createRefundRecord(Booking booking, Payment payment, int refundPercent,
            BigDecimal amount, String reason) {
        if (payment != null && payment.getStatus() != PaymentStatusEnum.REFUND_PENDING
                && payment.getStatus() != PaymentStatusEnum.REFUNDED) {
            PaymentStateMachine.validateTransition(payment.getStatus(), PaymentStatusEnum.REFUND_PENDING);
            payment.setStatus(PaymentStatusEnum.REFUND_PENDING);
            paymentRepository.save(payment);
        }

        Refund refund = Refund.builder()
                .booking(booking)
                .payment(payment)
                .amount(amount.setScale(2, RoundingMode.HALF_UP))
                .refundPercent(refundPercent)
                .reason(reason)
                .status(RefundStatusEnum.PENDING)
                .build();
        Refund saved = refundRepository.save(refund);

        if (walletService != null && saved.getAmount() != null && saved.getAmount().compareTo(BigDecimal.ZERO) > 0) {
            walletService.creditRefundToCustomerWallet(
                    booking, saved.getAmount(), reason, "REFUND_CREDIT_" + saved.getRefundId());
        }

        eventPublisher.publishEvent(new RefundRequestedEvent(
                saved.getRefundId(),
                booking.getBookingId(),
                payment != null ? payment.getPaymentId() : null,
                saved.getAmount(),
                reason));

        return toDto(saved);
    }

    @Transactional(readOnly = true)
    public List<RefundResponseDTO> listRefunds(
            String providerId, Long accommodationId, RefundStatusEnum status, int page, int size) {
        UserAuthProvider authProvider = userAuthProviderRepository.findByProviderUserId(providerId)
                .orElseThrow(() -> new NotFoundException("User auth provider not found"));
        User user = authProvider.getUser();

        PageRequest pageable = PageRequest.of(Math.max(0, page), Math.min(Math.max(1, size), 50));
        Page<Refund> refundPage;
        if (user.getRole() == UserRoleEnum.ROLE_ADMIN) {
            if (accommodationId != null) {
                refundPage = refundRepository.findByBooking_Room_RoomType_Accommodation_AccommodationId(
                        accommodationId, pageable);
            } else if (status != null) {
                refundPage = refundRepository.findByStatus(status, pageable);
            } else {
                refundPage = refundRepository.findAll(pageable);
            }
        } else {
            if (accommodationId == null) {
                throw new BadRequestException("Vui lòng truyền accommodationId để xem danh sách hoàn tiền của cơ sở.");
            }
            AccommodationAccessValidator.requireActiveManager(authProvider, accommodationId);
            refundPage = refundRepository.findByBooking_Room_RoomType_Accommodation_AccommodationId(
                    accommodationId, pageable);
        }

        return refundPage.stream().map(this::toDto).toList();
    }

    @Transactional
    public RefundResponseDTO approveRefund(String providerId, Long refundId) {
        User admin = resolveUser(providerId);
        if (admin.getRole() != UserRoleEnum.ROLE_ADMIN) {
            throw new AccessDeniedException("Chỉ Quản trị viên (Admin) mới có quyền phê duyệt hoàn tiền.");
        }

        Refund refund = refundRepository.findById(refundId)
                .orElseThrow(() -> new NotFoundException("Không tìm thấy yêu cầu hoàn tiền với ID: " + refundId));

        if (refund.getStatus() == RefundStatusEnum.COMPLETED) {
            throw new ConflictException("INVALID_STATE_TRANSITION", "Yêu cầu hoàn tiền này đã được xử lý trước đó.");
        }

        if (refund.getPayment() != null) {
            Payment payment = refund.getPayment();
            PaymentStateMachine.validateTransition(payment.getStatus(), PaymentStatusEnum.REFUNDED);
            payment.setStatus(PaymentStatusEnum.REFUNDED);
            paymentRepository.save(payment);
        }

        refund.setStatus(RefundStatusEnum.COMPLETED);
        refund.setProcessedBy(admin.getId());
        refund.setProcessedAt(LocalDateTime.now(BookingPolicyConstants.SYSTEM_ZONE_ID));
        Refund saved = refundRepository.save(refund);

        if (auditLogService != null) {
            auditLogService.record(admin.getId(), admin.getRole().name(), "APPROVE_REFUND",
                    "REFUND", String.valueOf(refundId),
                    java.util.Map.of("status", RefundStatusEnum.PENDING.name()),
                    java.util.Map.of("status", RefundStatusEnum.COMPLETED.name(), "amount", saved.getAmount()));
        }

        eventPublisher.publishEvent(new RefundCompletedEvent(
                saved.getRefundId(),
                saved.getBooking().getBookingId(),
                admin.getId(),
                saved.getAmount()));

        return toDto(saved);
    }

    private BookingDetailDTO executeCancellation(
            Booking booking, boolean canceledByHost, RefundCalculation calc, String reason) {
        BookingStatusEnum previousStatus = booking.getStatus();
        booking.setStatus(BookingStatusEnum.CANCELED);
        bookingRepository.save(booking);

        if (voucherService != null) {
            voucherService.releaseVoucherForBooking(
                    booking.getBookingId(),
                    canceledByHost ? "BOOKING_CANCELED_BY_HOST" : "BOOKING_CANCELED_BY_CUSTOMER");
        }

        if (previousStatus == BookingStatusEnum.CONFIRMED && calc.refundAmount().compareTo(BigDecimal.ZERO) > 0) {
            Payment successPayment = findLatestSuccessPayment(booking);
            createRefundRecord(booking, successPayment, calc.refundPercent(), calc.refundAmount(), reason);
        }

        eventPublisher.publishEvent(new BookingCanceledEvent(
                booking.getBookingId(),
                booking.getUser() != null ? booking.getUser().getId() : null,
                canceledByHost,
                calc.refundPercent(),
                calc.refundAmount(),
                reason));

        return toBookingDetailDTO(booking);
    }

    private BigDecimal resolvePaidAmount(Booking booking) {
        Payment p = findLatestSuccessPayment(booking);
        if (p != null && p.getAmount() != null) {
            return BigDecimal.valueOf(p.getAmount()).setScale(2, RoundingMode.HALF_UP);
        }
        return booking.getFinalPrice() != null
                ? BigDecimal.valueOf(booking.getFinalPrice()).setScale(2, RoundingMode.HALF_UP)
                : BigDecimal.ZERO;
    }

    private Payment findLatestSuccessPayment(Booking booking) {
        if (booking.getPayments() == null) {
            return null;
        }
        return booking.getPayments().stream()
                .filter(p -> p.getStatus() == PaymentStatusEnum.SUCCESS)
                .reduce((first, second) -> second)
                .orElse(null);
    }

    private User resolveUser(String providerId) {
        return userAuthProviderRepository.findByProviderUserId(providerId)
                .orElseThrow(() -> new NotFoundException("User auth provider not found"))
                .getUser();
    }

    private Booking findBookingOrThrow(Long bookingId) {
        return bookingRepository.findById(bookingId)
                .orElseThrow(() -> new NotFoundException("Booking not found"));
    }

    private RefundResponseDTO toDto(Refund r) {
        return RefundResponseDTO.builder()
                .refundId(r.getRefundId())
                .bookingId(r.getBooking() != null ? r.getBooking().getBookingId() : null)
                .paymentId(r.getPayment() != null ? r.getPayment().getPaymentId() : null)
                .amount(r.getAmount())
                .refundPercent(r.getRefundPercent())
                .reason(r.getReason())
                .status(r.getStatus())
                .processedBy(r.getProcessedBy())
                .processedAt(r.getProcessedAt())
                .createdAt(r.getCreatedAt())
                .build();
    }

    private BookingDetailDTO toBookingDetailDTO(Booking booking) {
        return BookingDetailDTO.builder()
                .bookingId(booking.getBookingId())
                .customerName(booking.getCustomerName())
                .customerPhone(booking.getCustomerPhone())
                .customerEmail(booking.getCustomerEmail())
                .checkInAt(booking.getCheckInAt())
                .checkOutAt(booking.getCheckOutAt())
                .originalPrice(booking.getOriginalPrice())
                .discountedPrice(booking.getDiscountedPrice())
                .finalPrice(booking.getFinalPrice())
                .status(booking.getStatus().name())
                .accommodationName(booking.getRoom().getRoomType().getAccommodation().getAccommodationName())
                .roomType(booking.getRoom().getRoomType().getName())
                .roomNumber(booking.getRoom().getName())
                .lat(booking.getRoom().getRoomType().getAccommodation().getLatitude())
                .lng(booking.getRoom().getRoomType().getAccommodation().getLongitude())
                .reviewId(booking.getReview() != null ? booking.getReview().getReviewId() : null)
                .build();
    }
}
