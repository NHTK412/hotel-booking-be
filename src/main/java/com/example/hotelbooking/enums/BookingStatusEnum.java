package com.example.hotelbooking.enums;

public enum BookingStatusEnum {
    // Chờ thanh toán (giữ phòng tối đa 15 phút)
    WAITING_FOR_PAYMENT,
    // Đã thanh toán & xác nhận đặt phòng
    CONFIRMED,
    // Đã nhận phòng
    CHECKED_IN,
    // Đã trả phòng
    CHECKED_OUT,
    // Hết hạn giữ chỗ chưa thanh toán
    EXPIRED,
    // Đã hủy
    CANCELED,
    // Khách không đến nhận phòng
    NO_SHOW
}
