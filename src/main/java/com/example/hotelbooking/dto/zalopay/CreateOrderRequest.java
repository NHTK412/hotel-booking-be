package com.example.hotelbooking.dto.zalopay;

import com.example.hotelbooking.enums.ProviderEnum;

import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Data
public class CreateOrderRequest {

    @NotNull(message = "Mã đơn đặt phòng (bookingId) không được để trống")
    private Long bookingId;

    private String description;

    private String idempotencyKey;

    private ProviderEnum provider = ProviderEnum.ZALOPAY;
}
