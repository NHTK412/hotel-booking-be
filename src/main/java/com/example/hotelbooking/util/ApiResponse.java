package com.example.hotelbooking.util;

import java.time.Instant;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class ApiResponse<T> {

    private Boolean success;
    private String code;
    private String message;

    @JsonInclude(JsonInclude.Include.ALWAYS)
    private T data;

    private List<FieldErrorDetail> errors;
    private String traceId;
    private String timestamp;

    public ApiResponse(Boolean success, String message, T data) {
        this.success = success;
        this.code = Boolean.TRUE.equals(success) ? "SUCCESS" : "ERROR";
        this.message = message;
        this.data = data;
        this.traceId = TraceIdHolder.currentOrGenerate();
        this.timestamp = Instant.now().toString();
    }

    public ApiResponse(Boolean success, String code, String message, T data) {
        this.success = success;
        this.code = code;
        this.message = message;
        this.data = data;
        this.traceId = TraceIdHolder.currentOrGenerate();
        this.timestamp = Instant.now().toString();
    }

    public static <T> ApiResponse<T> ok(String message, T data) {
        return new ApiResponse<>(true, "SUCCESS", message, data);
    }

    public static <T> ApiResponse<T> created(String message, T data) {
        return new ApiResponse<>(true, "CREATED", message, data);
    }

    public static <T> ApiResponse<T> error(String code, String message) {
        return ApiResponse.<T>builder()
                .success(false)
                .code(code)
                .message(message)
                .data(null)
                .traceId(TraceIdHolder.currentOrGenerate())
                .timestamp(Instant.now().toString())
                .build();
    }

    public static <T> ApiResponse<T> validationError(String message, List<FieldErrorDetail> errors, T legacyFieldMap) {
        return ApiResponse.<T>builder()
                .success(false)
                .code("VALIDATION_ERROR")
                .message(message)
                .data(legacyFieldMap)
                .errors(errors)
                .traceId(TraceIdHolder.currentOrGenerate())
                .timestamp(Instant.now().toString())
                .build();
    }
}
