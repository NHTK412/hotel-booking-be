package com.example.hotelbooking.integration;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

@SpringBootTest
@DisplayName("Full SecurityFilterChain & RBAC Integration Tests (HBV2-34)")
class FullSecurityFilterChainIntegrationTest {

    @Autowired
    private WebApplicationContext context;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context)
                .apply(springSecurity())
                .build();
    }

    @Test
    @DisplayName("Public endpoints (/vouchers) trả 200 OK không cần JWT")
    void publicEndpointsAccessibleWithoutAuth() throws Exception {
        mockMvc.perform(get("/vouchers"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));
    }

    @Test
    @DisplayName("Protected endpoints (/notifications, /admin/audit-logs) trả 401 Unauthorized khi không có JWT")
    void protectedEndpointsReturn401WithoutJwt() throws Exception {
        mockMvc.perform(get("/notifications"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/admin/audit-logs"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("RBAC: ROLE_CUSTOMER và ROLE_HOST bị chặn 403 Forbidden khi truy cập /admin/* (không trả 500)")
    void nonAdminBlockedFromAdminEndpointsWith403() throws Exception {
        mockMvc.perform(get("/admin/audit-logs").with(user("cust@test.com").roles("CUSTOMER")))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/admin/analytics/platform").with(user("host@test.com").roles("HOST")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("RBAC: ROLE_ADMIN truy cập thành công /admin/analytics/platform và /admin/audit-logs (200 OK)")
    void adminCanAccessAdminAnalyticsAndAuditLogs() throws Exception {
        mockMvc.perform(get("/admin/analytics/platform").with(user("admin@test.com").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.totalUsers").exists());

        mockMvc.perform(get("/admin/audit-logs").with(user("admin@test.com").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));
    }
}
