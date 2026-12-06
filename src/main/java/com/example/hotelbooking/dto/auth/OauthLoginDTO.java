package com.example.hotelbooking.dto.auth;

import com.example.hotelbooking.enums.AuthProviderTypeEnum;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@NoArgsConstructor
@AllArgsConstructor
@Getter
@Setter
@Builder
public class OauthLoginDTO {

    @NotNull(message = "Nhà cung cấp OAuth không được để trống")
    private AuthProviderTypeEnum provider;

    private String accessToken;

    @NotBlank(message = "OAuth ID Token không được để trống")
    private String idToken;

    private String deviceId;
    private String name;
    private String avatarUrl;
}
