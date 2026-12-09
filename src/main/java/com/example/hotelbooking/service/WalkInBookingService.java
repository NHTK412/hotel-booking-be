package com.example.hotelbooking.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.SimpleDateFormat;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Date;
import java.util.Map;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.example.hotelbooking.dto.booking.BookingDetailDTO;
import com.example.hotelbooking.dto.booking.WalkInBookingRequestDTO;
import com.example.hotelbooking.dto.booking.WalkInBookingResponseDTO;
import com.example.hotelbooking.dto.zalopay.ZaloPayResponseDTO;
import com.example.hotelbooking.enums.BookingSourceEnum;
import com.example.hotelbooking.enums.BookingStatusEnum;
import com.example.hotelbooking.enums.PaymentStatusEnum;
import com.example.hotelbooking.enums.ProviderEnum;
import com.example.hotelbooking.enums.StatusEnum;
import com.example.hotelbooking.exception.BadRequestException;
import com.example.hotelbooking.exception.ConflictException;
import com.example.hotelbooking.exception.NotFoundException;
import com.example.hotelbooking.model.Booking;
import com.example.hotelbooking.model.Payment;
import com.example.hotelbooking.model.Room;
import com.example.hotelbooking.model.RoomType;
import com.example.hotelbooking.model.User;
import com.example.hotelbooking.model.UserAuthProvider;
import com.example.hotelbooking.payment.PaymentGatewayAdapter;
import com.example.hotelbooking.payment.PaymentGatewayAdapter.CreateOrderCommand;
import com.example.hotelbooking.payment.PaymentGatewayFactory;
import com.example.hotelbooking.repository.BookingRepository;
import com.example.hotelbooking.repository.PaymentRepository;
import com.example.hotelbooking.repository.RoomRepository;
import com.example.hotelbooking.repository.RoomTypeRepository;
import com.example.hotelbooking.repository.UserAuthProviderRepository;
import com.example.hotelbooking.security.AccommodationAccessValidator;
import com.example.hotelbooking.util.BookingPolicyConstants;

import lombok.RequiredArgsConstructor;

/**
 * Service đặt phòng tại quầy (Walk-in PMS-lite — HBV2-55).
 * Dùng chung khóa phòng SELECT ... FOR UPDATE SKIP LOCKED với luồng Online để chống overbooking tuyệt đối.
 */
@Service
@RequiredArgsConstructor
public class WalkInBookingService {

    private final RoomTypeRepository roomTypeRepository;
    private final RoomRepository roomRepository;
    private final BookingRepository bookingRepository;
    private final PaymentRepository paymentRepository;
    private final UserAuthProviderRepository userAuthProviderRepository;
    private final PaymentGatewayFactory paymentGatewayFactory;

    @Autowired(required = false)
    private AuditLogService auditLogService;

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public WalkInBookingResponseDTO createWalkInBooking(
            String staffProviderId, WalkInBookingRequestDTO req, String clientIp) {

        UserAuthProvider staffAuth = userAuthProviderRepository.findByProviderUserId(staffProviderId)
                .orElseThrow(() -> new NotFoundException("User auth provider not found"));
        User staffUser = staffAuth.getUser();

        RoomType roomType = roomTypeRepository.findById(req.getRoomTypeId())
                .orElseThrow(() -> new NotFoundException("Không tìm thấy loại phòng #" + req.getRoomTypeId()));
        if (Boolean.TRUE.equals(roomType.getIsDeleted())
                || (roomType.getAccommodation() != null && Boolean.TRUE.equals(roomType.getAccommodation().getIsDeleted()))) {
            throw new NotFoundException("Loại phòng hoặc cơ sở lưu trú không tồn tại hoặc đã bị xóa.");
        }
        if (roomType.getStatus() == StatusEnum.INACTIVE) {
            throw new BadRequestException("Loại phòng này hiện đang tạm ngưng nhận đặt.");
        }

        Long accommodationId = roomType.getAccommodation().getAccommodationId();
        AccommodationAccessValidator.requireActiveStaff(staffAuth, accommodationId);

        LocalDate today = LocalDate.now(BookingPolicyConstants.SYSTEM_ZONE_ID);
        if (req.getCheckInDate().isBefore(today)) {
            throw new BadRequestException("Ngày nhận phòng không được ở trong quá khứ.");
        }
        if (!req.getCheckOutDate().isAfter(req.getCheckInDate())) {
            throw new BadRequestException("Ngày trả phòng phải sau ngày nhận phòng.");
        }

        long nights = req.getCheckOutDate().toEpochDay() - req.getCheckInDate().toEpochDay();
        if (nights < BookingPolicyConstants.MIN_BOOKING_NIGHTS || nights > BookingPolicyConstants.MAX_BOOKING_NIGHTS) {
            throw new BadRequestException("Số đêm đặt phòng phải từ " + BookingPolicyConstants.MIN_BOOKING_NIGHTS
                    + " đến " + BookingPolicyConstants.MAX_BOOKING_NIGHTS + " đêm.");
        }

        String method = req.getPaymentMethod() != null ? req.getPaymentMethod().trim().toUpperCase() : "CASH";
        if (!"CASH".equals(method) && !"VNPAY".equals(method)) {
            throw new BadRequestException("Phương thức thanh toán tại quầy chỉ hỗ trợ CASH (Tiền mặt) hoặc VNPAY.");
        }

        LocalDateTime checkInAt = req.getCheckInDate().atTime(BookingPolicyConstants.STANDARD_CHECKIN_HOUR, 0);
        LocalDateTime checkOutAt = req.getCheckOutDate().atTime(BookingPolicyConstants.STANDARD_CHECKOUT_HOUR, 0);

        // Dùng chung khóa phòng FOR UPDATE SKIP LOCKED với luồng đặt Online -> chống overbooking 100%
        Room lockedRoom = roomRepository.findFirstAvailableRoomForUpdateSkipLocked(
                        req.getRoomTypeId(), checkInAt, checkOutAt)
                .orElseThrow(() -> new ConflictException("ROOM_NOT_AVAILABLE",
                        "Không còn phòng trống cho loại phòng và khoảng thời gian đã chọn."));

        if (bookingRepository.existsOverlappingBooking(lockedRoom.getRoomId(), checkInAt, checkOutAt)) {
            throw new ConflictException("ROOM_NOT_AVAILABLE",
                    "Phòng vừa được đặt bởi khách hàng khác, vui lòng thử lại.");
        }

        BigDecimal pricePerNight = BigDecimal.valueOf(roomType.getPrice());
        BigDecimal originalTotal = pricePerNight.multiply(BigDecimal.valueOf(nights)).setScale(2, RoundingMode.HALF_UP);
        BigDecimal discountAmount = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        BigDecimal finalPrice = originalTotal.max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);

        LocalDateTime now = LocalDateTime.now(BookingPolicyConstants.SYSTEM_ZONE_ID);

        Booking booking = new Booking();
        booking.setRoom(lockedRoom);
        booking.setUser(null);
        booking.setBookingSource(BookingSourceEnum.WALK_IN);
        booking.setCreatedByUserId(staffUser.getId());
        booking.setCustomerName(req.getCustomerName().trim());
        booking.setCustomerPhone(req.getCustomerPhone().trim());
        booking.setCustomerEmail(req.getCustomerEmail() != null && !req.getCustomerEmail().isBlank()
                ? req.getCustomerEmail().trim()
                : null);
        booking.setCheckInAt(checkInAt);
        booking.setCheckOutAt(checkOutAt);
        booking.setOriginalPrice(originalTotal.doubleValue());
        booking.setDiscountedPrice(discountAmount.doubleValue());
        booking.setFinalPrice(finalPrice.doubleValue());

        String paymentUrl = null;
        String txnRef;
        PaymentStatusEnum paymentStatus;
        ProviderEnum paymentProvider;

        if ("CASH".equals(method)) {
            boolean checkInNow = !Boolean.FALSE.equals(req.getCheckInImmediately());
            booking.setStatus(checkInNow ? BookingStatusEnum.CHECKED_IN : BookingStatusEnum.CONFIRMED);
            if (checkInNow) {
                booking.setActualCheckInAt(now);
            }
            Booking savedBooking = bookingRepository.save(booking);

            txnRef = "CASH_" + savedBooking.getBookingId() + "_" + UUID.randomUUID().toString().substring(0, 8);
            paymentProvider = ProviderEnum.CASH;
            paymentStatus = PaymentStatusEnum.SUCCESS;

            Payment cashPayment = new Payment();
            cashPayment.setBooking(savedBooking);
            cashPayment.setProvider(ProviderEnum.CASH);
            cashPayment.setProviderTransId(txnRef);
            cashPayment.setAmount(finalPrice.doubleValue());
            cashPayment.setStatus(PaymentStatusEnum.SUCCESS);
            paymentRepository.save(cashPayment);

            booking = savedBooking;
        } else {
            // VNPAY QR tại quầy: tạo WAITING_FOR_PAYMENT (TTL 15 phút) + URL thanh toán VNPay 2.1.0
            booking.setStatus(BookingStatusEnum.WAITING_FOR_PAYMENT);
            booking.setExpiredAt(now.plusMinutes(15));
            Booking savedBooking = bookingRepository.save(booking);

            String dateStr = new SimpleDateFormat("yyMMdd").format(new Date());
            txnRef = dateStr + "_WI" + UUID.randomUUID().toString().replace("-", "").substring(0, 6)
                    + "_" + savedBooking.getBookingId();
            paymentProvider = ProviderEnum.VNPAY;
            paymentStatus = PaymentStatusEnum.PENDING;

            PaymentGatewayAdapter vnPayAdapter = paymentGatewayFactory.getAdapter(ProviderEnum.VNPAY);
            long amountVnd = finalPrice.setScale(0, RoundingMode.HALF_UP).longValue();
            ZaloPayResponseDTO gwRes = vnPayAdapter.createOrder(new CreateOrderCommand(
                    savedBooking.getBookingId(),
                    txnRef,
                    staffUser.getEmail(),
                    amountVnd,
                    "Thanh toan tai quay don #" + savedBooking.getBookingId(),
                    clientIp));
            paymentUrl = gwRes.getPaymentUrl() != null ? gwRes.getPaymentUrl() : gwRes.getOrderUrl();

            Payment vnpayPayment = new Payment();
            vnpayPayment.setBooking(savedBooking);
            vnpayPayment.setProvider(ProviderEnum.VNPAY);
            vnpayPayment.setProviderTransId(txnRef);
            vnpayPayment.setAmount(finalPrice.doubleValue());
            vnpayPayment.setStatus(PaymentStatusEnum.PENDING);
            vnpayPayment.setOrderUrl(paymentUrl);
            paymentRepository.save(vnpayPayment);

            booking = savedBooking;
        }

        if (auditLogService != null) {
            auditLogService.record(staffUser.getId(), staffUser.getRole().name(), "CREATE_WALKIN_BOOKING",
                    "BOOKING", String.valueOf(booking.getBookingId()),
                    Map.of(),
                    Map.of("source", BookingSourceEnum.WALK_IN.name(),
                            "paymentMethod", paymentProvider.name(),
                            "status", booking.getStatus().name(),
                            "finalPrice", booking.getFinalPrice()));
        }

        BookingDetailDTO detail = BookingDetailDTO.builder()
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
                .accommodationName(roomType.getAccommodation().getAccommodationName())
                .roomType(roomType.getName())
                .roomNumber(lockedRoom.getName())
                .lat(roomType.getAccommodation().getLatitude())
                .lng(roomType.getAccommodation().getLongitude())
                .bookingSource(booking.getBookingSource().name())
                .paymentProvider(paymentProvider.name())
                .build();

        return WalkInBookingResponseDTO.builder()
                .booking(detail)
                .paymentProvider(paymentProvider.name())
                .paymentStatus(paymentStatus.name())
                .paymentUrl(paymentUrl)
                .txnRef(txnRef)
                .build();
    }
}
