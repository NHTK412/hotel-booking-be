package com.example.hotelbooking.exception;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authorization.AuthorizationDeniedException;

import com.example.hotelbooking.security.handler.CustomAccessDeniedHandler;
import com.example.hotelbooking.security.handler.CustomAuthenticationEntryPoint;
import com.example.hotelbooking.util.ApiResponse;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

@DisplayName("Unit Tests for GlobalExceptionHandler & Security JSON Error Handlers (HBV2-11)")
class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    @DisplayName("Spring Security AccessDeniedException returns 403 ACCESS_DENIED (not 500)")
    void springSecurityAccessDenied_Returns403() {
        var ex = new org.springframework.security.access.AccessDeniedException("Access Denied");
        ResponseEntity<ApiResponse<Object>> res = handler.handleAccessDeniedException(ex);

        assertEquals(HttpStatus.FORBIDDEN, res.getStatusCode());
        assertNotNull(res.getBody());
        assertFalse(res.getBody().getSuccess());
        assertEquals("ACCESS_DENIED", res.getBody().getCode());
        assertNotNull(res.getBody().getTraceId());
    }

    @Test
    @DisplayName("Spring Security AuthorizationDeniedException returns 403 ACCESS_DENIED (not 500)")
    void authorizationDenied_Returns403() {
        var ex = new AuthorizationDeniedException("Access Denied");
        ResponseEntity<ApiResponse<Object>> res = handler.handleAccessDeniedException(ex);

        assertEquals(HttpStatus.FORBIDDEN, res.getStatusCode());
        assertEquals("ACCESS_DENIED", res.getBody().getCode());
    }

    @Test
    @DisplayName("TooManyRequestsException returns 429 with Retry-After header")
    void tooManyRequests_Returns429WithRetryAfter() {
        var ex = new TooManyRequestsException("Vượt quá giới hạn yêu cầu", 45);
        ResponseEntity<ApiResponse<Object>> res = handler.handleTooManyRequestsException(ex);

        assertEquals(HttpStatus.TOO_MANY_REQUESTS, res.getStatusCode());
        assertEquals("45", res.getHeaders().getFirst(HttpHeaders.RETRY_AFTER));
        assertEquals("RATE_LIMIT_EXCEEDED", res.getBody().getCode());
    }

    @Test
    @DisplayName("Unhandled exception returns 500 without leaking sensitive internal message")
    void generalException_MasksInternalMessage() {
        var ex = new RuntimeException("SQL syntax error near 'SELECT password FROM users'");
        ResponseEntity<ApiResponse<Object>> res = handler.handleGeneralException(ex);

        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, res.getStatusCode());
        assertEquals("INTERNAL_SERVER_ERROR", res.getBody().getCode());
        assertFalse(res.getBody().getMessage().contains("SELECT password"));
        assertNotNull(res.getBody().getTraceId());
    }

    @Test
    @DisplayName("CustomAuthenticationEntryPoint & CustomAccessDeniedHandler write JSON ErrorResponse")
    void securityHandlers_WriteStandardJson() throws Exception {
        var entryPoint = new CustomAuthenticationEntryPoint();
        var req401 = new MockHttpServletRequest();
        var res401 = new MockHttpServletResponse();
        entryPoint.commence(req401, res401, new BadCredentialsException("Bad token"));

        assertEquals(401, res401.getStatus());
        JsonNode json401 = objectMapper.readTree(res401.getContentAsString());
        assertFalse(json401.get("success").asBoolean());
        assertEquals("UNAUTHORIZED", json401.get("code").asText());
        assertTrue(json401.hasNonNull("traceId"));

        var deniedHandler = new CustomAccessDeniedHandler();
        var req403 = new MockHttpServletRequest();
        var res403 = new MockHttpServletResponse();
        deniedHandler.handle(req403, res403, new org.springframework.security.access.AccessDeniedException("Denied"));

        assertEquals(403, res403.getStatus());
        JsonNode json403 = objectMapper.readTree(res403.getContentAsString());
        assertFalse(json403.get("success").asBoolean());
        assertEquals("ACCESS_DENIED", json403.get("code").asText());
        assertTrue(json403.hasNonNull("traceId"));
    }
}
