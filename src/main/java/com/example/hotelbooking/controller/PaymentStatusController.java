package com.example.hotelbooking.controller;

import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.example.hotelbooking.enums.BookingStatusEnum;
import com.example.hotelbooking.enums.PaymentStatusEnum;
import com.example.hotelbooking.enums.UserRoleEnum;
import com.example.hotelbooking.exception.AccessDeniedException;
import com.example.hotelbooking.exception.NotFoundException;
import com.example.hotelbooking.model.Booking;
import com.example.hotelbooking.model.Payment;
import com.example.hotelbooking.model.UserAuthProvider;
import com.example.hotelbooking.repository.BookingRepository;
import com.example.hotelbooking.repository.UserAuthProviderRepository;
import com.example.hotelbooking.security.AccommodationAccessValidator;
import com.example.hotelbooking.security.CustomUserDetails;
import com.example.hotelbooking.service.CheckInQrService;
import com.example.hotelbooking.util.ApiResponse;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;

@Tag(name = "16. Kiểm Tra Trạng Thái Thanh Toán (Payment Polling)", description = "API xác minh trạng thái thanh toán của đơn đặt phòng sau khi quay về từ cổng thanh toán")
@RestController
@RequestMapping("/payments")
@RequiredArgsConstructor
public class PaymentStatusController {

    private final BookingRepository bookingRepository;
    private final UserAuthProviderRepository userAuthProviderRepository;
    private final CheckInQrService checkInQrService;

    @Operation(summary = "Kiểm tra trạng thái thanh toán & nhận QR Check-in (Chủ đơn / Admin / Manager)")
    @GetMapping("/bookings/{bookingId}/status")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getPaymentStatus(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @PathVariable Long bookingId) {
        UserAuthProvider auth = userAuthProviderRepository.findByProviderUserId(userDetails.getProviderId())
                .orElseThrow(() -> new NotFoundException("User auth provider not found"));
        Booking booking = bookingRepository.findById(bookingId)
                .orElseThrow(() -> new NotFoundException("Không tìm thấy đơn đặt phòng #" + bookingId));

        UserRoleEnum role = auth.getUser().getRole();
        if (role == UserRoleEnum.ROLE_CUSTOMER) {
            if (booking.getUser() == null || !booking.getUser().getId().equals(auth.getUser().getId())) {
                throw new AccessDeniedException("Bạn không có quyền xem trạng thái thanh toán của đơn đặt phòng này.");
            }
        } else if (role == UserRoleEnum.ROLE_HOST) {
            Long accId = booking.getRoom().getRoomType().getAccommodation().getAccommodationId();
            AccommodationAccessValidator.requireActiveManager(auth, accId);
        }

        Payment latestPayment = (booking.getPayments() != null && !booking.getPayments().isEmpty())
                ? booking.getPayments().getLast()
                : null;

        boolean paid = booking.getStatus() == BookingStatusEnum.CONFIRMED
                || booking.getStatus() == BookingStatusEnum.CHECKED_IN
                || booking.getStatus() == BookingStatusEnum.CHECKED_OUT
                || (latestPayment != null && latestPayment.getStatus() == PaymentStatusEnum.SUCCESS);

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("bookingId", booking.getBookingId());
        data.put("bookingStatus", booking.getStatus());
        data.put("paid", paid);
        data.put("finalPrice", booking.getFinalPrice());
        data.put("expiredAt", booking.getExpiredAt());
        data.put("paymentId", latestPayment != null ? latestPayment.getPaymentId() : null);
        data.put("paymentStatus", latestPayment != null ? latestPayment.getStatus() : null);
        data.put("provider", latestPayment != null && latestPayment.getProvider() != null
                ? latestPayment.getProvider().name()
                : null);
        data.put("appTransId", latestPayment != null ? latestPayment.getProviderTransId() : null);
        data.put("checkInQrToken", booking.getStatus() == BookingStatusEnum.CONFIRMED
                ? checkInQrService.generateTokenForBooking(booking)
                : null);

        return ResponseEntity.ok(new ApiResponse<>(true, "Lấy trạng thái thanh toán thành công", data));
    }
}
