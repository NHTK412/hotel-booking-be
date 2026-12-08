package com.example.hotelbooking.dto.feedback;

import java.time.LocalDateTime;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class GuestFeedbackDTO {
    private Long feedbackId;
    private Long bookingId;
    private Long accommodationId;
    private String accommodationName;
    private Long roomTypeId;
    private String roomTypeName;
    private String roomNumber;
    private Integer rating;
    private String comment;
    private String customerName;
    private LocalDateTime createdAt;
}
