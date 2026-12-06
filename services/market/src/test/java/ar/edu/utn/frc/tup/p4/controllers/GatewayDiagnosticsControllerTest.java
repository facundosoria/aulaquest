package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Integration tests for the three-tier gateway diagnostics endpoints
 * (public ping, authenticated whoami, MS-scoped internal).
 */
@SpringBootTest
class GatewayDiagnosticsControllerTest {

    @Autowired
    private WebApplicationContext webApplicationContext;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        this.mockMvc = MockMvcBuilders.webAppContextSetup(this.webApplicationContext)
                .apply(springSecurity())
                .build();
    }

    @Test
    @DisplayName("GET /api/market/public/ping - 200 OK sin headers de identidad (chequeo anti-spoofing)")
    void pingShouldBeAccessibleWithoutAnyHeaders() throws Exception {
        mockMvc.perform(get("/api/market/public/ping"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.service").value("market-service"));
    }

    @Test
    @DisplayName("GET /api/market/whoami - 200 OK y hace eco del principal autenticado")
    void whoamiShouldEchoAuthenticatedPrincipal() throws Exception {
        mockMvc.perform(get("/api/market/whoami")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, "usr-student-001")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "STUDENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.principal").value("usr-student-001"));
    }

    @Test
    @DisplayName("GET /api/market/internal - 403 Forbidden sin la authority market.catalog.read")
    void internalShouldRejectWithoutRequiredAuthority() throws Exception {
        mockMvc.perform(get("/api/market/internal")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, "usr-student-001")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "STUDENT"))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("GET /api/market/internal - 200 OK con rol MS y scope market.catalog.read")
    void internalShouldAllowServiceWithMsRoleAndRequiredScope() throws Exception {
        mockMvc.perform(get("/api/market/internal")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "service")
                        .header(IdentityHeaders.SERVICE_ID, "users-service")
                        .header(IdentityHeaders.SERVICE_SCOPES, "MS,market.catalog.read"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.principal").value("users-service"));
    }

    @Test
    @DisplayName("GET /api/market/whoami - the body keys are exactly the snake_case wire names")
    void whoamiBodyUsesExactlyTheSnakeCaseKeys() throws Exception {
        String body = mockMvc.perform(get("/api/market/whoami")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, "usr-student-001")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "STUDENT"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        Map<String, Object> json = JsonMapper.builder().build().readValue(body, new TypeReference<>() { });
        assertThat(json.keySet()).containsExactlyInAnyOrder(
                "service", "path", "received_headers", "principal", "authorities");
        assertThat(json.keySet()).doesNotContain("receivedHeaders");
    }
}
