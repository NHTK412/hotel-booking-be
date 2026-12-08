package com.example.hotelbooking.model;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import com.example.hotelbooking.enums.BookingSourceEnum;
import com.example.hotelbooking.enums.BookingStatusEnum;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "Bookings", indexes = {
    @Index(name = "idx_booking_room_status_dates", columnList = "roomId, status, checkInAt, checkOutAt"),
    @Index(name = "idx_booking_user_status", columnList = "userId, status"),
    @Index(name = "idx_booking_status_expired", columnList = "status, expiredAt"),
    @Index(name = "idx_booking_dates", columnList = "checkInAt, checkOutAt")
})
@NoArgsConstructor
@AllArgsConstructor
@Getter
@Setter
public class Booking extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "bookingId")
    private Long bookingId;

    @Column(name = "checkInAt", nullable = false)
    private LocalDateTime checkInAt;

    @Column(name = "checkOutAt", nullable = false)
    private LocalDateTime checkOutAt;

    @Column(name = "originalPrice", nullable = false)
    private Double originalPrice;

    @Column(name = "discountedPrice")
    private Double discountedPrice;

    @Column(name = "finalPrice", nullable = false)
    private Double finalPrice;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private BookingStatusEnum status;

    // tên người đặt phòng
    @Column(name = "customerName", nullable = false)
    private String customerName;

    // số điện thoại người đặt phòng
    @Column(name = "customerPhone", nullable = false)
    private String customerPhone;

    @Column(name = "customerEmail", nullable = true)
    private String customerEmail;

    @ManyToOne(fetch = jakarta.persistence.FetchType.LAZY)
    @JoinColumn(name = "userId", nullable = true)
    private User user;

    @ManyToOne(fetch = jakarta.persistence.FetchType.LAZY)
    @JoinColumn(name = "roomId", nullable = false)
    private Room room;

    @OneToOne(mappedBy = "booking")
    private Review review = null;

    @OneToMany(mappedBy = "booking")
    private List<Payment> payments = new ArrayList<>();

    // Thời gian hủy
    @Column(name = "expiredAt")
    private LocalDateTime expiredAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "booking_source", nullable = false)
    private BookingSourceEnum bookingSource = BookingSourceEnum.ONLINE;

    @Column(name = "created_by_user_id")
    private Long createdByUserId;

    @Column(name = "actual_check_in_at")
    private LocalDateTime actualCheckInAt;

    @Column(name = "actual_check_out_at")
    private LocalDateTime actualCheckOutAt;
}
