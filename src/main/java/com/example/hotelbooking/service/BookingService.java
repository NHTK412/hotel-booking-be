package com.example.hotelbooking.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.example.hotelbooking.dto.booking.BookingDetailDTO;
import com.example.hotelbooking.dto.booking.BookingReportMonthDTO;
import com.example.hotelbooking.dto.booking.BookingRequestDTO;
import com.example.hotelbooking.dto.booking.BookingSummaryDTO;
import com.example.hotelbooking.enums.AccommodationStaffRoleEnum;
import com.example.hotelbooking.enums.BookingStatusEnum;
import com.example.hotelbooking.enums.StatusEnum;
import com.example.hotelbooking.enums.UserRoleEnum;
import com.example.hotelbooking.exception.AccessDeniedException;
import com.example.hotelbooking.exception.BadRequestException;
import com.example.hotelbooking.exception.ConflictException;
import com.example.hotelbooking.exception.NotFoundException;
import com.example.hotelbooking.model.AccommodationStaff;
import com.example.hotelbooking.model.Booking;
import com.example.hotelbooking.model.Room;
import com.example.hotelbooking.model.RoomType;
import com.example.hotelbooking.model.User;
import com.example.hotelbooking.model.UserAuthProvider;
import com.example.hotelbooking.repository.BookingRepository;
import com.example.hotelbooking.repository.RoomRepository;
import com.example.hotelbooking.repository.RoomTypeRepository;
import com.example.hotelbooking.repository.UserAuthProviderRepository;
import com.example.hotelbooking.repository.UserRepository;
import com.example.hotelbooking.security.AccommodationAccessValidator;
import com.example.hotelbooking.statemachine.BookingStateMachine;
import com.example.hotelbooking.util.BookingPolicyConstants;
import com.example.hotelbooking.util.PaginationUtil;
import com.google.firebase.messaging.FirebaseMessagingException;

import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;

@Service
@Transactional
public class BookingService {

        private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(BookingService.class);
        public static final boolean ALLOW_OVERBOOKING = false;

        private final BookingRepository bookingRepository;
        private final RoomTypeRepository roomTypeRepository;
        private final RoomRepository roomRepository;
        private final UserRepository userRepository;
        private final UserAuthProviderRepository userAuthProviderRepository;
        private final FcmService fcmService;
        private final VoucherService voucherService;

        @org.springframework.beans.factory.annotation.Autowired(required = false)
        private org.springframework.context.ApplicationEventPublisher eventPublisher;

        @org.springframework.beans.factory.annotation.Autowired(required = false)
        private NotificationService notificationService;

        @org.springframework.beans.factory.annotation.Autowired(required = false)
        private AuditLogService auditLogService;

        @org.springframework.beans.factory.annotation.Autowired(required = false)
        private WalletService walletService;

        public BookingService(BookingRepository bookingRepository, RoomTypeRepository roomTypeRepository,
                        RoomRepository roomRepository, UserRepository userRepository,
                        UserAuthProviderRepository userAuthProviderRepository, FcmService fcmService,
                        VoucherService voucherService) {
                this.bookingRepository = bookingRepository;
                this.roomTypeRepository = roomTypeRepository;
                this.roomRepository = roomRepository;
                this.userRepository = userRepository;
                this.userAuthProviderRepository = userAuthProviderRepository;
                this.fcmService = fcmService;
                this.voucherService = voucherService;
        }

        private void requireOperationalAccess(UserAuthProvider userAuthProvider, Long accommodationId) {
                AccommodationAccessValidator.requireActiveStaff(userAuthProvider, accommodationId);
        }

        private void requireFinancialReportAccess(UserAuthProvider userAuthProvider, Long accommodationId) {
                AccommodationAccessValidator.requireActiveManager(userAuthProvider, accommodationId);
        }

        @Transactional(isolation = Isolation.READ_COMMITTED)
        public BookingDetailDTO createBooking(String username, BookingRequestDTO bookingRequestDTO) {

                if (bookingRequestDTO.getCheckInDate() == null || bookingRequestDTO.getCheckOutDate() == null) {
                        throw new BadRequestException("Check-in and check-out dates are required");
                }
                LocalDate today = LocalDate.now(BookingPolicyConstants.SYSTEM_ZONE_ID);
                if (bookingRequestDTO.getCheckInDate().isBefore(today)) {
                        throw new BadRequestException("Check-in date cannot be in the past");
                }
                if (bookingRequestDTO.getCheckInDate().isAfter(today.plusDays(BookingPolicyConstants.MAX_ADVANCE_BOOKING_DAYS))) {
                        throw new BadRequestException("Ngày nhận phòng không được đặt trước quá "
                                        + BookingPolicyConstants.MAX_ADVANCE_BOOKING_DAYS + " ngày.");
                }
                if (!bookingRequestDTO.getCheckOutDate().isAfter(bookingRequestDTO.getCheckInDate())) {
                        throw new BadRequestException("Check-out date must be after check-in date");
                }

                long numOfNightsLong = bookingRequestDTO.getCheckOutDate().toEpochDay()
                                - bookingRequestDTO.getCheckInDate().toEpochDay();
                if (numOfNightsLong < BookingPolicyConstants.MIN_BOOKING_NIGHTS
                                || numOfNightsLong > BookingPolicyConstants.MAX_BOOKING_NIGHTS) {
                        throw new BadRequestException("Số đêm đặt phòng phải từ "
                                        + BookingPolicyConstants.MIN_BOOKING_NIGHTS + " đến "
                                        + BookingPolicyConstants.MAX_BOOKING_NIGHTS + " đêm.");
                }

                final LocalDateTime checkInAt = bookingRequestDTO.getCheckInDate()
                                .atTime(BookingPolicyConstants.STANDARD_CHECKIN_HOUR, 0);
                final LocalDateTime checkOutAt = bookingRequestDTO.getCheckOutDate()
                                .atTime(BookingPolicyConstants.STANDARD_CHECKOUT_HOUR, 0);

                final Room lockedRoom = roomRepository
                                .findFirstAvailableRoomForUpdateSkipLocked(
                                                bookingRequestDTO.getRoomTypeId(),
                                                checkInAt,
                                                checkOutAt)
                                .orElseThrow(() -> {
                                        var rtOpt = roomTypeRepository.findById(bookingRequestDTO.getRoomTypeId());
                                        if (rtOpt.isPresent()) {
                                                var rt = rtOpt.get();
                                                if (Boolean.TRUE.equals(rt.getIsDeleted())
                                                                || (rt.getAccommodation() != null
                                                                                && Boolean.TRUE.equals(rt.getAccommodation().getIsDeleted()))) {
                                                        return new NotFoundException("Loại phòng hoặc cơ sở lưu trú không tồn tại hoặc đã bị xóa.");
                                                }
                                                if (rt.getStatus() == StatusEnum.INACTIVE) {
                                                        return new BadRequestException(
                                                                        "Loại phòng này hiện đang tạm ngưng nhận đặt (INACTIVE), quý khách chỉ có thể xem thông tin.");
                                                }
                                        }
                                        return new ConflictException("ROOM_NOT_AVAILABLE",
                                                        "Không còn phòng trống cho loại phòng và khoảng thời gian đã chọn.");
                                });

                if (!ALLOW_OVERBOOKING && bookingRepository.existsOverlappingBooking(
                                lockedRoom.getRoomId(), checkInAt, checkOutAt)) {
                        throw new ConflictException("ROOM_NOT_AVAILABLE",
                                        "Phòng vừa được đặt bởi khách hàng khác, vui lòng thử lại.");
                }

                final UserAuthProvider userAuthProvider = userAuthProviderRepository.findByProviderUserId(username)
                                .orElseThrow(() -> new NotFoundException("User auth provider not found"));

                final User user = userAuthProvider.getUser();

                Booking booking = new Booking();
                booking.setRoom(lockedRoom);
                booking.setUser(user);
                booking.setCustomerName(bookingRequestDTO.getCustomerName());
                booking.setCustomerPhone(bookingRequestDTO.getCustomerPhone());
                booking.setCustomerEmail(bookingRequestDTO.getCustomerEmail());
                booking.setCheckInAt(checkInAt);
                booking.setCheckOutAt(checkOutAt);

                BigDecimal unitPrice = BigDecimal.valueOf(lockedRoom.getRoomType().getPrice())
                                .setScale(2, RoundingMode.HALF_UP);
                BigDecimal originalPriceBd = unitPrice.multiply(BigDecimal.valueOf(numOfNightsLong))
                                .setScale(2, RoundingMode.HALF_UP);
                BigDecimal discountPercent = lockedRoom.getRoomType().getDiscount() != null
                                ? BigDecimal.valueOf(lockedRoom.getRoomType().getDiscount())
                                : BigDecimal.ZERO;
                if (discountPercent.compareTo(BigDecimal.ZERO) < 0) {
                        discountPercent = BigDecimal.ZERO;
                } else if (discountPercent.compareTo(BigDecimal.valueOf(100)) > 0) {
                        discountPercent = BigDecimal.valueOf(100);
                }
                BigDecimal discountAmount = originalPriceBd
                                .multiply(discountPercent)
                                .divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
                BigDecimal finalPriceBd = originalPriceBd.subtract(discountAmount)
                                .max(BigDecimal.ZERO)
                                .setScale(2, RoundingMode.HALF_UP);

                booking.setOriginalPrice(originalPriceBd.doubleValue());
                booking.setDiscountedPrice(discountPercent.doubleValue());
                booking.setFinalPrice(finalPriceBd.doubleValue());
                booking.setStatus(BookingStatusEnum.WAITING_FOR_PAYMENT);
                booking.setExpiredAt(LocalDateTime.now(BookingPolicyConstants.SYSTEM_ZONE_ID)
                                .plusMinutes(BookingPolicyConstants.BOOKING_HOLD_TIMEOUT_MINUTES));

                bookingRepository.save(booking);

                String appliedVoucherCode = null;
                BigDecimal voucherDiscountAmount = null;
                if (VoucherService.FEATURE_VOUCHER_ENABLED
                                && voucherService != null
                                && bookingRequestDTO.getVoucherCode() != null
                                && !bookingRequestDTO.getVoucherCode().isBlank()) {
                        Long accommodationId = lockedRoom.getRoomType().getAccommodation().getAccommodationId();
                        voucherDiscountAmount = voucherService.redeemVoucherForBooking(
                                        bookingRequestDTO.getVoucherCode(),
                                        user,
                                        booking,
                                        accommodationId,
                                        finalPriceBd);
                        appliedVoucherCode = bookingRequestDTO.getVoucherCode().trim().toUpperCase(java.util.Locale.ROOT);
                        BigDecimal afterVoucher = finalPriceBd.subtract(voucherDiscountAmount)
                                        .max(BigDecimal.ZERO)
                                        .setScale(2, RoundingMode.HALF_UP);
                        booking.setFinalPrice(afterVoucher.doubleValue());
                        bookingRepository.save(booking);
                }

                if (eventPublisher != null) {
                        eventPublisher.publishEvent(new com.example.hotelbooking.event.BookingCreatedEvent(
                                        booking.getBookingId(),
                                        user.getId(),
                                        lockedRoom.getRoomType().getAccommodation().getAccommodationName(),
                                        lockedRoom.getRoomType().getName(),
                                        booking.getFinalPrice()));
                }

                return mapToBookingDetailDTO(booking, appliedVoucherCode, voucherDiscountAmount);
        }

        @Transactional
        public BookingDetailDTO getBookingById(String providerId, Long bookingId) {

                UserAuthProvider userAuthProvider = userAuthProviderRepository.findByProviderUserId(providerId)
                                .orElseThrow(() -> new NotFoundException("User auth provider not found"));

                UserRoleEnum userRole = userAuthProvider.getUser().getRole();

                final Booking booking = bookingRepository.findById(bookingId)
                                .orElseThrow(() -> new NotFoundException("Booking not found"));

                if (userRole == UserRoleEnum.ROLE_HOST) {
                        Long bookingAccommodationId = booking.getRoom().getRoomType().getAccommodation()
                                        .getAccommodationId();
                        requireOperationalAccess(userAuthProvider, bookingAccommodationId);

                } else if (userRole == UserRoleEnum.ROLE_CUSTOMER) {
                        Long bookingUserId = booking.getUser().getId();
                        Long providerUserId = userAuthProvider.getUser().getId();

                        if (!bookingUserId.equals(providerUserId)) {
                                throw new AccessDeniedException("Booking not found for the customer");
                        }
                }

                return mapToBookingDetailDTO(booking);
        }

        @Transactional
        public List<BookingSummaryDTO> getBookingByAccommodationId(String providerId, Long accommodationId, int page,
                        int size) {

                UserAuthProvider userAuthProvider = userAuthProviderRepository.findByProviderUserId(providerId)
                                .orElseThrow(() -> new NotFoundException("User auth provider not found"));

                requireOperationalAccess(userAuthProvider, accommodationId);

                Pageable pageable = PaginationUtil.of(page, size);

                Page<Booking> bookingsPage = bookingRepository
                                .findByRoom_RoomType_Accommodation_AccommodationId(accommodationId, pageable);

                return bookingsPage.stream()
                                .map(booking -> BookingSummaryDTO.builder()
                                                .bookingId(booking.getBookingId())
                                                .customerName(booking.getCustomerName())
                                                .customerEmail(booking.getCustomerEmail())
                                                .customerPhone(booking.getCustomerPhone())
                                                .status(booking.getStatus().name())
                                                .finalPrice(booking.getFinalPrice())
                                                .build())
                                .toList();
        }

        private BookingDetailDTO mapToBookingDetailDTO(Booking booking) {
                String voucherCode = null;
                BigDecimal voucherDiscountAmount = null;
                if (voucherService != null && booking.getBookingId() != null) {
                        var usageOpt = voucherService.findUsageForBooking(booking.getBookingId());
                        if (usageOpt.isPresent()) {
                                var usage = usageOpt.get();
                                voucherCode = usage.getVoucher() != null ? usage.getVoucher().getCode() : null;
                                voucherDiscountAmount = usage.getDiscountAmount();
                        }
                }
                return mapToBookingDetailDTO(booking, voucherCode, voucherDiscountAmount);
        }

        private BookingDetailDTO mapToBookingDetailDTO(Booking booking, String voucherCode, BigDecimal voucherDiscountAmount) {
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
                                .voucherCode(voucherCode)
                                .voucherDiscountAmount(voucherDiscountAmount)
                                .status(booking.getStatus().name())
                                .accommodationName(booking.getRoom().getRoomType().getAccommodation()
                                                .getAccommodationName())
                                .roomType(booking.getRoom().getRoomType().getName())
                                .roomNumber(booking.getRoom().getName())
                                .lat(booking.getRoom().getRoomType().getAccommodation().getLatitude())
                                .lng(booking.getRoom().getRoomType().getAccommodation().getLongitude())
                                .reviewId((booking.getReview() != null) ? booking.getReview().getReviewId() : null)
                                .build();
        }

        @Transactional
        public BookingDetailDTO updateBookingStatus(String providerId, Long bookingId, BookingStatusEnum status) {

                UserAuthProvider userAuthProvider = userAuthProviderRepository.findByProviderUserId(providerId)
                                .orElseThrow(() -> new NotFoundException("User auth provider not found"));

                final Booking booking = bookingRepository.findById(bookingId)
                                .orElseThrow(() -> new NotFoundException("Booking not found"));

                Long bookingAccommodationId = booking.getRoom().getRoomType().getAccommodation().getAccommodationId();

                AccommodationStaff activeStaff = AccommodationAccessValidator.requireActiveStaff(
                                userAuthProvider, bookingAccommodationId);

                if (activeStaff != null && activeStaff.getRole() == AccommodationStaffRoleEnum.ROLE_RECEPTIONIST) {
                        boolean allowedForReceptionist = status == BookingStatusEnum.CHECKED_IN
                                        || status == BookingStatusEnum.CHECKED_OUT
                                        || status == BookingStatusEnum.NO_SHOW;
                        if (!allowedForReceptionist) {
                                throw new AccessDeniedException(
                                                "Nhân viên lễ tân chỉ có quyền thực hiện Check-in, Check-out hoặc đánh dấu NO_SHOW.");
                        }
                }

                BookingStateMachine.validateTransition(booking.getStatus(), status);

                if (status == BookingStatusEnum.NO_SHOW && booking.getCheckInAt() != null) {
                        LocalDateTime noShowAllowedAt = booking.getCheckInAt()
                                        .plusHours(BookingPolicyConstants.NO_SHOW_GRACE_HOURS);
                        if (LocalDateTime.now(BookingPolicyConstants.SYSTEM_ZONE_ID).isBefore(noShowAllowedAt)) {
                                throw new ConflictException("INVALID_STATE_TRANSITION",
                                                "Chỉ được đánh dấu NO_SHOW sau giờ Check-in tiêu chuẩn "
                                                                + BookingPolicyConstants.NO_SHOW_GRACE_HOURS + " giờ.");
                        }
                }

                BookingStatusEnum oldStatus = booking.getStatus();
                LocalDateTime now = LocalDateTime.now(BookingPolicyConstants.SYSTEM_ZONE_ID);
                if (status == BookingStatusEnum.CHECKED_IN && booking.getActualCheckInAt() == null) {
                        booking.setActualCheckInAt(now);
                }
                if (status == BookingStatusEnum.CHECKED_OUT) {
                        booking.setActualCheckOutAt(now);
                }
                booking.setStatus(status);
                bookingRepository.save(booking);

                if (status == BookingStatusEnum.CHECKED_OUT && walletService != null) {
                        walletService.settleEscrowOnCheckout(booking);
                }

                if (auditLogService != null) {
                        Long actorId = userAuthProvider.getUser() != null ? userAuthProvider.getUser().getId() : null;
                        String actorRole = (userAuthProvider.getUser() != null && userAuthProvider.getUser().getRole() != null)
                                        ? userAuthProvider.getUser().getRole().name() : null;
                        auditLogService.record(actorId, actorRole, "UPDATE_BOOKING_STATUS",
                                        "BOOKING", String.valueOf(bookingId),
                                        Map.of("status", oldStatus.name()),
                                        Map.of("status", status.name()));
                }

                return mapToBookingDetailDTO(booking);
        }

        public List<BookingSummaryDTO> getBookingsByCustomerAndMonth(
                        String providerId, Integer day, Integer month, Integer year, BookingStatusEnum status, int page,
                        int size) {

                UserAuthProvider userAuthProvider = userAuthProviderRepository.findByProviderUserId(providerId)
                                .orElseThrow(() -> new NotFoundException("User auth provider not found"));

                Pageable pageable = PaginationUtil.of(page, size);

                LocalDateTime start = null;
                LocalDateTime end = null;

                if (day != null && month != null && year != null) {
                        start = LocalDate.of(year, month, day).atStartOfDay();
                        end = start.plusDays(1);
                } else if (month != null && year != null) {
                        start = LocalDate.of(year, month, 1).atStartOfDay();
                        end = start.plusMonths(1);
                }

                Page<Booking> bookingsPage = bookingRepository.findBookingsByCustomer(
                                start,
                                end,
                                status,
                                userAuthProvider.getUser().getId(),
                                pageable);

                return bookingsPage.stream()
                                .map(booking -> BookingSummaryDTO.builder()
                                                .bookingId(booking.getBookingId())
                                                .customerName(booking.getCustomerName())
                                                .customerEmail(booking.getCustomerEmail())
                                                .customerPhone(booking.getCustomerPhone())
                                                .status(booking.getStatus().name())
                                                .finalPrice(booking.getFinalPrice())
                                                .checkInAt(booking.getCheckInAt())
                                                .checkOutAt(booking.getCheckOutAt())
                                                .build())
                                .toList();
        }

        @Transactional
        public BookingDetailDTO cancelBookingByCustomer(String providerId, Long bookingId) {

                UserAuthProvider userAuthProvider = userAuthProviderRepository.findByProviderUserId(providerId)
                                .orElseThrow(() -> new NotFoundException("User auth provider not found"));

                final Booking booking = bookingRepository.findById(bookingId)
                                .orElseThrow(() -> new NotFoundException("Booking not found"));
                Long bookingUserId = booking.getUser().getId();
                Long providerUserId = userAuthProvider.getUser().getId();
                if (!bookingUserId.equals(providerUserId)) {
                        throw new AccessDeniedException("Booking not found for the customer");
                }
                BookingStateMachine.validateTransition(booking.getStatus(), BookingStatusEnum.CANCELED);
                booking.setStatus(BookingStatusEnum.CANCELED);
                bookingRepository.save(booking);
                if (voucherService != null) {
                        voucherService.releaseVoucherForBooking(booking.getBookingId(), "BOOKING_CANCELED_BY_CUSTOMER");
                }

                return mapToBookingDetailDTO(booking);
        }

        public List<BookingSummaryDTO> getBookingsByAccommodationAndStatus(
                        String providerId, Long accommodationId, BookingStatusEnum status, int page, int size) {

                UserAuthProvider userAuthProvider = userAuthProviderRepository.findByProviderUserId(providerId)
                                .orElseThrow(() -> new NotFoundException("User auth provider not found"));

                requireOperationalAccess(userAuthProvider, accommodationId);

                Pageable pageable = PaginationUtil.of(page, size);

                Page<Booking> bookingsPage = bookingRepository
                                .findBookingsByHost(accommodationId, status, pageable);

                return bookingsPage.stream()
                                .map(this::mapToBookingSummaryDTO)
                                .toList();
        }

        public List<BookingSummaryDTO> getBookingsForHost(
                        String providerId, Long accommodationId, BookingStatusEnum status, int page, int size) {

                UserAuthProvider userAuthProvider = userAuthProviderRepository.findByProviderUserId(providerId)
                                .orElseThrow(() -> new NotFoundException("User auth provider not found"));

                if (userAuthProvider.getUser() != null && userAuthProvider.getUser().getRole() == UserRoleEnum.ROLE_ADMIN) {
                        Pageable pageable = PaginationUtil.of(page, size);
                        Page<Booking> bookingsPage = (accommodationId != null)
                                        ? bookingRepository.findBookingsByHost(accommodationId, status, pageable)
                                        : bookingRepository.findAll(pageable);
                        return bookingsPage.stream().map(this::mapToBookingSummaryDTO).toList();
                }

                List<AccommodationStaff> staffs = userAuthProvider.getUser() != null
                                ? userAuthProvider.getUser().getAccommodationStaffs()
                                : null;
                if (staffs == null || staffs.isEmpty()) {
                        return List.of();
                }

                List<Long> managedAccommodationIds = AccommodationAccessValidator.getActiveStaffAccommodationIds(userAuthProvider)
                                .stream().toList();
                if (managedAccommodationIds.isEmpty()) {
                        return List.of();
                }

                Pageable pageable = PaginationUtil.of(page, size);
                Page<Booking> bookingsPage;

                if (accommodationId != null) {
                        if (!managedAccommodationIds.contains(accommodationId)) {
                                throw new AccessDeniedException("Accommodation not found for the provider");
                        }
                        bookingsPage = bookingRepository.findBookingsByHost(accommodationId, status, pageable);
                } else {
                        bookingsPage = bookingRepository.findBookingsByHostMultiple(managedAccommodationIds, status, pageable);
                }

                return bookingsPage.stream()
                                .map(this::mapToBookingSummaryDTO)
                                .toList();
        }

        private BookingSummaryDTO mapToBookingSummaryDTO(Booking booking) {
                Long accommodationId = null;
                String accommodationName = null;
                String roomTypeName = null;
                String roomNumber = null;

                if (booking.getRoom() != null) {
                        roomNumber = booking.getRoom().getName();
                        if (booking.getRoom().getRoomType() != null) {
                                roomTypeName = booking.getRoom().getRoomType().getName();
                                if (booking.getRoom().getRoomType().getAccommodation() != null) {
                                        accommodationId = booking.getRoom().getRoomType().getAccommodation().getAccommodationId();
                                        accommodationName = booking.getRoom().getRoomType().getAccommodation().getAccommodationName();
                                }
                        }
                }

                return BookingSummaryDTO.builder()
                                .bookingId(booking.getBookingId())
                                .customerName(booking.getCustomerName())
                                .customerEmail(booking.getCustomerEmail())
                                .customerPhone(booking.getCustomerPhone())
                                .status(booking.getStatus() != null ? booking.getStatus().name() : null)
                                .finalPrice(booking.getFinalPrice())
                                .checkInAt(booking.getCheckInAt())
                                .checkOutAt(booking.getCheckOutAt())
                                .accommodationId(accommodationId)
                                .accommodationName(accommodationName)
                                .roomTypeName(roomTypeName)
                                .roomNumber(roomNumber)
                                .build();
        }

        public BookingDetailDTO updateBookingStatusByHost(
                        String providerId, Long bookingId, BookingStatusEnum status) {
                return updateBookingStatus(providerId, bookingId, status);
        }

        public Long getTodayGuests(String providerId, Long accommodationId) {
                UserAuthProvider userAuthProvider = userAuthProviderRepository.findByProviderUserId(providerId)
                                .orElseThrow(() -> new NotFoundException("User auth provider not found"));

                requireOperationalAccess(userAuthProvider, accommodationId);

                LocalDateTime todayStart = LocalDate.now(BookingPolicyConstants.SYSTEM_ZONE_ID).atStartOfDay();
                LocalDateTime todayEnd = todayStart.plusDays(1);

                return bookingRepository.countGuestsInPeriod(
                                accommodationId,
                                BookingStatusEnum.CHECKED_IN,
                                todayStart,
                                todayEnd);
        }

        public Long getTodayCheckIns(String providerId, Long accommodationId) {
                UserAuthProvider userAuthProvider = userAuthProviderRepository.findByProviderUserId(providerId)
                                .orElseThrow(() -> new NotFoundException("User auth provider not found"));

                requireOperationalAccess(userAuthProvider, accommodationId);

                LocalDateTime todayStart = LocalDate.now().atStartOfDay();
                LocalDateTime todayEnd = todayStart.plusDays(1);

                return bookingRepository.countCheckInsBetween(
                                accommodationId,
                                BookingStatusEnum.CHECKED_IN,
                                todayStart,
                                todayEnd);
        }

        public Double getTodayRevenue(String providerId, Long accommodationId) {
                UserAuthProvider userAuthProvider = userAuthProviderRepository.findByProviderUserId(providerId)
                                .orElseThrow(() -> new NotFoundException("User auth provider not found"));

                requireFinancialReportAccess(userAuthProvider, accommodationId);

                LocalDateTime todayStart = LocalDate.now().atStartOfDay();
                LocalDateTime todayEnd = todayStart.plusDays(1);

                return bookingRepository.calculateRevenueBetween(
                                accommodationId,
                                BookingStatusEnum.CHECKED_OUT,
                                todayStart,
                                todayEnd);
        }

        public Double getMonthRevenue(String providerId, Long accommodationId) {
                UserAuthProvider userAuthProvider = userAuthProviderRepository.findByProviderUserId(providerId)
                                .orElseThrow(() -> new NotFoundException("User auth provider not found"));

                requireFinancialReportAccess(userAuthProvider, accommodationId);

                LocalDateTime monthStart = LocalDate.now().withDayOfMonth(1).atStartOfDay();
                LocalDateTime monthEnd = monthStart.plusMonths(1);

                return bookingRepository.calculateRevenueBetween(
                                accommodationId,
                                BookingStatusEnum.CHECKED_OUT,
                                monthStart,
                                monthEnd);
        }

        public Double getRevenueInDateRange(String providerId, Long accommodationId, LocalDate startDate, LocalDate endDate) {
                UserAuthProvider userAuthProvider = userAuthProviderRepository.findByProviderUserId(providerId)
                                .orElseThrow(() -> new NotFoundException("User auth provider not found"));

                requireFinancialReportAccess(userAuthProvider, accommodationId);

                LocalDateTime startDateTime = startDate.atStartOfDay();
                LocalDateTime endDateTime = endDate.plusDays(1).atStartOfDay();

                return bookingRepository.calculateRevenueBetween(
                                accommodationId,
                                BookingStatusEnum.CHECKED_OUT,
                                startDateTime,
                                endDateTime);
        }

        public List<Map<String, Double>> getMonthlyRevenue(String providerId, Long accommodationId, int year) {
                UserAuthProvider userAuthProvider = userAuthProviderRepository.findByProviderUserId(providerId)
                                .orElseThrow(() -> new NotFoundException("User auth provider not found"));

                requireFinancialReportAccess(userAuthProvider, accommodationId);

                List<Map<String, Object>> rawList = bookingRepository.fetchMonthlyRevenue(accommodationId, year);
                return rawList.stream()
                                .map(entry -> Map.of(
                                                "month", ((Number) entry.get("month")).doubleValue(),
                                                "revenue", ((Number) entry.get("revenue")).doubleValue()))
                                .collect(Collectors.toList());
        }

        public List<Map<String, Double>> getYearlyRevenue(String providerId, Long accommodationId) {
                UserAuthProvider userAuthProvider = userAuthProviderRepository.findByProviderUserId(providerId)
                                .orElseThrow(() -> new NotFoundException("User auth provider not found"));

                requireFinancialReportAccess(userAuthProvider, accommodationId);

                List<Map<String, Object>> rawList = bookingRepository.fetchYearlyRevenue(accommodationId);
                return rawList.stream()
                                .map(entry -> Map.of(
                                                "year", ((Number) entry.get("year")).doubleValue(),
                                                "revenue", ((Number) entry.get("revenue")).doubleValue()))
                                .collect(Collectors.toList());
        }

        public Map<String, Object> getBookingStatistics(String providerId, Long accommodationId,
                        LocalDate startDate, LocalDate endDate) {
                UserAuthProvider userAuthProvider = userAuthProviderRepository.findByProviderUserId(providerId)
                                .orElseThrow(() -> new NotFoundException("User auth provider not found"));

                requireFinancialReportAccess(userAuthProvider, accommodationId);

                LocalDateTime startDateTime = startDate.atStartOfDay();
                LocalDateTime endDateTime = endDate.plusDays(1).atStartOfDay();

                return bookingRepository.fetchBookingStatistics(accommodationId, startDateTime, endDateTime);
        }

        public List<Map<String, Object>> getRevenueByRoomType(String providerId, Long accommodationId,
                        LocalDate startDate, LocalDate endDate) {
                UserAuthProvider userAuthProvider = userAuthProviderRepository.findByProviderUserId(providerId)
                                .orElseThrow(() -> new NotFoundException("User auth provider not found"));

                requireFinancialReportAccess(userAuthProvider, accommodationId);

                LocalDateTime startDateTime = startDate.atStartOfDay();
                LocalDateTime endDateTime = endDate.plusDays(1).atStartOfDay();

                return bookingRepository.fetchBookingTrends(accommodationId, startDateTime, endDateTime);
        }

        public Double getTotalRevenueInDateRange(String providerId, Long accommodationId, LocalDate startDate, LocalDate endDate) {
                return getRevenueInDateRange(providerId, accommodationId, startDate, endDate);
        }

        public Long getTotalBookingsInDateRange(String providerId, Long accommodationId, LocalDate startDate, LocalDate endDate) {
                UserAuthProvider userAuthProvider = userAuthProviderRepository.findByProviderUserId(providerId)
                                .orElseThrow(() -> new NotFoundException("User auth provider not found"));

                requireFinancialReportAccess(userAuthProvider, accommodationId);

                LocalDateTime startDateTime = startDate.atStartOfDay();
                LocalDateTime endDateTime = endDate.plusDays(1).atStartOfDay();

                return bookingRepository.countBookingsByCheckInBetween(accommodationId, startDateTime, endDateTime);
        }

        public Long getTotalCanceledBookingsInDateRange(String providerId, Long accommodationId, LocalDate startDate, LocalDate endDate) {
                UserAuthProvider userAuthProvider = userAuthProviderRepository.findByProviderUserId(providerId)
                                .orElseThrow(() -> new NotFoundException("User auth provider not found"));

                requireFinancialReportAccess(userAuthProvider, accommodationId);

                LocalDateTime startDateTime = startDate.atStartOfDay();
                LocalDateTime endDateTime = endDate.plusDays(1).atStartOfDay();

                return bookingRepository.countCanceledBookingsBetween(accommodationId, startDateTime, endDateTime);
        }

        public Long getTotalNightsInDateRange(String providerId, Long accommodationId, LocalDate startDate, LocalDate endDate) {
                UserAuthProvider userAuthProvider = userAuthProviderRepository.findByProviderUserId(providerId)
                                .orElseThrow(() -> new NotFoundException("User auth provider not found"));

                requireFinancialReportAccess(userAuthProvider, accommodationId);

                LocalDateTime startDateTime = startDate.atStartOfDay();
                LocalDateTime endDateTime = endDate.plusDays(1).atStartOfDay();

                return bookingRepository.calculateTotalNightsBetween(accommodationId, startDateTime, endDateTime);
        }

        public List<BookingReportMonthDTO> getMonthlyBookingReport(
                        String providerId, Long accommodationId, int year) {
                UserAuthProvider userAuthProvider = userAuthProviderRepository.findByProviderUserId(providerId)
                                .orElseThrow(() -> new NotFoundException("User auth provider not found"));

                requireFinancialReportAccess(userAuthProvider, accommodationId);

                LocalDateTime startDateTime = LocalDate.of(year, 1, 1).atStartOfDay();
                LocalDateTime endDateTime = LocalDate.of(year + 1, 1, 1).atStartOfDay();

                List<Map<String, Object>> rows = bookingRepository.countBookingsByMonthForAccommodation(
                                accommodationId, startDateTime, endDateTime);

                return rows.stream()
                                .map(row -> BookingReportMonthDTO.builder()
                                                .month(((Number) row.get("month")).intValue())
                                                .totalBookings(((Number) row.get("totalBookings")).longValue())
                                                .build())
                                .toList();
        }

        @Scheduled(fixedDelay = 60000)
        @SchedulerLock(name = "expirePendingBookings", lockAtMostFor = "2m", lockAtLeastFor = "10s")
        @Transactional
        public void expirePendingBookings() {
                List<Booking> expiredBookings = bookingRepository
                                .findByStatusAndExpiredAtBefore(BookingStatusEnum.WAITING_FOR_PAYMENT,
                                                LocalDateTime.now(BookingPolicyConstants.SYSTEM_ZONE_ID));

                for (Booking booking : expiredBookings) {
                        BookingStateMachine.validateTransition(booking.getStatus(), BookingStatusEnum.EXPIRED);
                        booking.setStatus(BookingStatusEnum.EXPIRED);
                        if (voucherService != null) {
                                voucherService.releaseVoucherForBooking(booking.getBookingId(), "BOOKING_EXPIRED");
                        }
                        if (eventPublisher != null && booking.getUser() != null) {
                                String accName = (booking.getRoom() != null
                                                && booking.getRoom().getRoomType() != null
                                                && booking.getRoom().getRoomType().getAccommodation() != null)
                                                                ? booking.getRoom().getRoomType().getAccommodation().getAccommodationName()
                                                                : "";
                                eventPublisher.publishEvent(new com.example.hotelbooking.event.BookingExpiredEvent(
                                                booking.getBookingId(), booking.getUser().getId(), accName));
                        }
                }

                bookingRepository.saveAll(expiredBookings);
        }

        @Scheduled(cron = "0 0 8 * * ?", zone = BookingPolicyConstants.SYSTEM_TIMEZONE)
        @SchedulerLock(name = "notificationForTodayCheckIns", lockAtMostFor = "15m", lockAtLeastFor = "1m")
        @Transactional
        public void notificationForTodayCheckIns() throws FirebaseMessagingException {
                LocalDateTime todayStart = LocalDate.now(BookingPolicyConstants.SYSTEM_ZONE_ID).atStartOfDay();
                LocalDateTime todayEnd = todayStart.plusDays(1);

                List<Booking> todayCheckIns = bookingRepository
                                .findByStatusInAndCheckInAtGreaterThanEqualAndCheckInAtLessThan(
                                                List.of(BookingStatusEnum.CONFIRMED), todayStart, todayEnd);

                for (Booking booking : todayCheckIns) {
                        String title = "Reminder: Upcoming Check-in Today";
                        String body = "Dear " + booking.getCustomerName()
                                        + ", your check-in for booking ID "
                                        + booking.getBookingId()
                                        + " is scheduled for today. Please be prepared!";
                        if (notificationService != null && booking.getUser() != null) {
                                try {
                                        notificationService.createAndDispatch(
                                                        booking.getUser().getId(),
                                                        com.example.hotelbooking.enums.NotificationTypeEnum.CHECKIN_REMINDER,
                                                        title,
                                                        body,
                                                        "BOOKING",
                                                        booking.getBookingId());
                                } catch (Exception ex) {
                                        log.error("Không thể lưu/gửi thông báo nhắc Check-in cho booking {}: {}",
                                                        booking.getBookingId(), ex.getMessage());
                                }
                        } else if (booking.getUser() != null && booking.getUser().getDevices() != null
                                        && !booking.getUser().getDevices().isEmpty()) {
                                try {
                                        fcmService.sendNotification(
                                                        title,
                                                        body,
                                                        booking.getUser().getDevices().getLast().getFcmToken());
                                } catch (Exception ex) {
                                        log.error("Không thể gửi thông báo nhắc Check-in cho booking {}: {}",
                                                        booking.getBookingId(), ex.getMessage());
                                }
                        }
                }
        }
}
