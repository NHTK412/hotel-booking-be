package com.example.hotelbooking.dto.booking;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import lombok.Builder;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@Builder
public class BookingDetailDTO {
    private Long bookingId;

    // customer info
    private String customerName;
    private String customerPhone;
    private String customerEmail;

    // booking dates
    private LocalDateTime checkInAt;
    private LocalDateTime checkOutAt;

    // prices
    private Double originalPrice;
    private Double discountedPrice;
    private Double finalPrice;

    // voucher info (optional)
    private String voucherCode;
    private BigDecimal voucherDiscountAmount;

    // booking status
    private String status;

    // Thông tin phòng
    private String accommodationName;
    private String roomType;
    private String roomNumber;
    private Double lat;
    private Double lng;

    // Thông tin đánh giá (nếu có)
    private Long reviewId;

    // Nguồn đặt phòng (ONLINE / WALK_IN) & phương thức thanh toán
    private String bookingSource;
    private String paymentProvider;

}
