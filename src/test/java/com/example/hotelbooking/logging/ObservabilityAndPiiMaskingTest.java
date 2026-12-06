package com.example.hotelbooking.logging;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import com.example.hotelbooking.config.TraceIdFilter;
import com.example.hotelbooking.util.TraceIdHolder;

@SpringBootTest
@DisplayName("Observability Tests: Actuator, TraceIdFilter & PII Masking (HBV2-36)")
class ObservabilityAndPiiMaskingTest {

    @Autowired
    private WebApplicationContext context;

    @Test
    @DisplayName("PiiMaskingUtil che mờ email, SĐT VN, Bearer JWT, password và OTP trong log")
    void piiMaskingMasksSensitiveFields() {
        String raw = "User nguyenvana@gmail.com phone 0901234567 sent Authorization: Bearer eyJhbG.eyJzdWI.sig123 password=Secret123 otp=654321";
        String masked = PiiMaskingUtil.mask(raw);

        assertFalse(masked.contains("nguyenvana@gmail.com"));
        assertTrue(masked.contains("ng***@gmail.com"));
        assertFalse(masked.contains("0901234567"));
        assertTrue(masked.contains("090****567"));
        assertFalse(masked.contains("eyJhbG.eyJzdWI.sig123"));
        assertTrue(masked.contains("Bearer ***"));
        assertFalse(masked.contains("Secret123"));
        assertFalse(masked.contains("654321"));
    }

    @Test
    @DisplayName("TraceIdFilter sinh X-Trace-Id, lưu MDC trong request và dọn sạch MDC sau khi kết thúc")
    void traceIdFilterManagesHeaderAndMdc() throws Exception {
        TraceIdFilter filter = new TraceIdFilter();
        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/vouchers");
        req.addHeader(TraceIdHolder.TRACE_ID_HEADER, "custom-trace-123");
        MockHttpServletResponse res = new MockHttpServletResponse();

        final String[] captured = new String[1];
        filter.doFilter(req, res, (request, response) -> captured[0] = MDC.get(TraceIdHolder.TRACE_ID_KEY));

        assertEquals("custom-trace-123", captured[0]);
        assertEquals("custom-trace-123", res.getHeader(TraceIdHolder.TRACE_ID_HEADER));
        assertNull(MDC.get(TraceIdHolder.TRACE_ID_KEY));

        // Tự sinh UUID khi không truyền header
        MockHttpServletRequest req2 = new MockHttpServletRequest("GET", "/vouchers");
        MockHttpServletResponse res2 = new MockHttpServletResponse();
        filter.doFilter(req2, res2, new MockFilterChain());
        assertNotNull(res2.getHeader(TraceIdHolder.TRACE_ID_HEADER));
    }

    @Test
    @DisplayName("Actuator: /actuator/health công khai; /actuator/metrics chặn non-admin (403) và cho phép ROLE_ADMIN (200)")
    void actuatorSecurityAndTraceIdHeader() throws Exception {
        MockMvc mockMvc = MockMvcBuilders.webAppContextSetup(context)
                .apply(springSecurity())
                .addFilter(new TraceIdFilter())
                .build();

        mockMvc.perform(get("/actuator/health"))
                .andExpect(header().exists(TraceIdHolder.TRACE_ID_HEADER));

        mockMvc.perform(get("/actuator/metrics").with(user("cust@test.com").roles("CUSTOMER")))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/actuator/metrics").with(user("admin@test.com").roles("ADMIN")))
                .andExpect(status().isOk());
    }
}
