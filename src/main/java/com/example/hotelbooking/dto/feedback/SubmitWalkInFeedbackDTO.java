package com.example.hotelbooking.dto.feedback;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class SubmitWalkInFeedbackDTO {

    @NotBlank(message = "Mã xác thực QR phản hồi không được để trống")
    private String token;

    @NotNull(message = "Điểm đánh giá không được để trống")
    @Min(value = 1, message = "Điểm đánh giá tối thiểu là 1 sao")
    @Max(value = 5, message = "Điểm đánh giá tối đa là 5 sao")
    private Integer rating;

    @Size(max = 2000, message = "Nội dung phản hồi tối đa 2000 ký tự")
    private String comment;

    @Size(max = 150, message = "Tên khách hàng tối đa 150 ký tự")
    private String customerName;
}
