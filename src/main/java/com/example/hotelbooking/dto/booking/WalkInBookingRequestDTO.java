package com.example.hotelbooking.dto.booking;

import java.time.LocalDate;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class WalkInBookingRequestDTO {

    @NotNull(message = "Loại phòng (roomTypeId) không được để trống")
    private Long roomTypeId;

    @NotBlank(message = "Tên khách hàng không được để trống")
    @Size(max = 150, message = "Tên khách hàng tối đa 150 ký tự")
    private String customerName;

    @NotBlank(message = "Số điện thoại khách hàng không được để trống")
    @Size(max = 20, message = "Số điện thoại tối đa 20 ký tự")
    private String customerPhone;

    private String customerEmail;

    @NotNull(message = "Ngày nhận phòng không được để trống")
    private LocalDate checkInDate;

    @NotNull(message = "Ngày trả phòng không được để trống")
    private LocalDate checkOutDate;

    /**
     * Phương thức thanh toán tại quầy: CASH (Tiền mặt) hoặc VNPAY (Quét mã VNPay QR).
     */
    @NotBlank(message = "Phương thức thanh toán không được để trống (CASH hoặc VNPAY)")
    private String paymentMethod = "CASH";

    /**
     * Áp dụng cho thanh toán CASH: true -> CHECKED_IN ngay lập tức; false -> CONFIRMED.
     */
    private Boolean checkInImmediately = true;
}
