package com.example.hotelbooking.exception;

public class ServiceUnavailableException extends RuntimeException {
    private final String errorCode;

    public ServiceUnavailableException(String errorCode, String message) {
        super(message);
        this.errorCode = errorCode != null ? errorCode : "SERVICE_UNAVAILABLE";
    }

    public String getErrorCode() {
        return errorCode;
    }
}
