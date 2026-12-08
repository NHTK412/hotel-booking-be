package com.example.hotelbooking.dto.booking;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class WalkInBookingResponseDTO {
    private BookingDetailDTO booking;
    private String paymentProvider;
    private String paymentStatus;
    private String paymentUrl;
    private String txnRef;
}
