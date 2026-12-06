package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.administration.controllers.ParameterController;
import ar.edu.utn.frc.tup.p4.administration.services.GlobalParameterService;
import testsupport.SecuredTestController;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.Environment;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.context.WebApplicationContext;

import java.util.List;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Integration tests of the Gateway security edge (US-03 T5): exercises the
 * real Spring context (GatewayAuthenticationFilter, SecurityConfig,
 * ErrorApiSecurityHandler, GlobalExceptionHandler) end to end through HTTP
 * headers, instead of unit-testing each piece in isolation.
 *
 * <p>No production controller with role-based {@code @PreAuthorize} exists
 * yet, so {@link SecuredTestController} stands in for one via
 * {@code @Import}. No {@code app.security.gateway.shared-secret} is set
 * here (matches the current default): see
 * {@link GatewayTrustIntegrationTest} for the origin-verification path.</p>
 */
@Tag("integration")
@SpringBootTest(properties = {
        // Gateway v3 prefixes, pinned here because the shared test properties
        // do not define them and several controllers map them without default.
        "app.api.private-path=/api/backoffice",
        "app.api.public-path=/api/backoffice/public"})
@Import(SecuredTestController.class)
class GatewaySecurityIntegrationTest {

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private Environment environment;

    /** Service behind the real ParameterController, so the edge is tested without the database. */
    @MockitoBean
    private GlobalParameterService parameterService;

    private MockMvc mockMvc;

    /**
     * Base path of the real ParameterController, resolved from its mapping so the
     * test keeps working when the literal becomes the app.api.private-path placeholder.
     */
    private String parametersPath() {
        RequestMapping mapping = ParameterController.class.getAnnotation(RequestMapping.class);
        return environment.resolveRequiredPlaceholders(mapping.value()[0]);
    }

    @BeforeEach
    void setUpMockMvc() {
        this.mockMvc = MockMvcBuilders.webAppContextSetup(this.webApplicationContext)
                .apply(springSecurity())
                .build();
    }

    @Test
    @DisplayName("A public endpoint is reachable without any Gateway headers")
    void ping_withoutHeaders_returns200() throws Exception {
        mockMvc.perform(get("/ping")).andExpect(status().isOk());
    }

    @Test
    @DisplayName("A protected endpoint without identity headers is rejected as unauthenticated")
    void adminOnly_withoutHeaders_returns401WithErrorApi() throws Exception {
        mockMvc.perform(get(SecuredTestController.ADMIN_ONLY_PATH))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.error").value("Unauthorized"));
    }

    @Test
    @DisplayName("A valid ADMIN identity reaches an ADMIN-only endpoint")
    void adminOnly_withAdminRole_returns200() throws Exception {
        mockMvc.perform(get(SecuredTestController.ADMIN_ONLY_PATH)
                        .header("X-Principal-Type", "user")
                        .header("X-User-Id", "c0c5941e-b886-5f54-944d-cad965f6909f")
                        .header("X-User-Roles", "ADMIN"))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("A PROFESSOR identity is rejected from an ADMIN-only endpoint with ErrorApi 403")
    void adminOnly_withProfessorRole_returns403WithErrorApi() throws Exception {
        mockMvc.perform(get(SecuredTestController.ADMIN_ONLY_PATH)
                        .header("X-Principal-Type", "user")
                        .header("X-User-Id", "ea1f484e-7d18-5547-a4f6-91f4c53d0bb2")
                        .header("X-User-Roles", "PROFESSOR"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.error").value("Forbidden"));
    }

    @Test
    @DisplayName("A PROFESSOR identity reaches an ADMIN-or-PROFESSOR endpoint")
    void adminOrProfessor_withProfessorRole_returns200() throws Exception {
        mockMvc.perform(get(SecuredTestController.ADMIN_OR_PROFESSOR_PATH)
                        .header("X-Principal-Type", "user")
                        .header("X-User-Id", "ea1f484e-7d18-5547-a4f6-91f4c53d0bb2")
                        .header("X-User-Roles", "PROFESSOR"))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("A STUDENT identity is rejected from an ADMIN-or-PROFESSOR endpoint")
    void adminOrProfessor_withStudentRole_returns403() throws Exception {
        mockMvc.perform(get(SecuredTestController.ADMIN_OR_PROFESSOR_PATH)
                        .header("X-Principal-Type", "user")
                        .header("X-User-Id", "acbd9131-0977-5d4b-8ad6-6dff310c7c03")
                        .header("X-User-Roles", "STUDENT"))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("The legacy PROFESOR role name is outside the Gateway v3 contract and leaves no identity")
    void adminOrProfessor_withLegacyProfesorRole_returns401() throws Exception {
        mockMvc.perform(get(SecuredTestController.ADMIN_OR_PROFESSOR_PATH)
                        .header("X-Principal-Type", "user")
                        .header("X-User-Id", "ea1f484e-7d18-5547-a4f6-91f4c53d0bb2")
                        .header("X-User-Roles", "PROFESOR"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("A GESTOR identity is authenticated but no current endpoint grants it access")
    void adminOnly_withGestorRole_returns403() throws Exception {
        mockMvc.perform(get(SecuredTestController.ADMIN_ONLY_PATH)
                        .header("X-Principal-Type", "user")
                        .header("X-User-Id", "930e6787-fbcf-5b49-a333-3ae9e2a4a9a9")
                        .header("X-User-Roles", "GESTOR"))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("An endpoint under the configured public path is reachable without Gateway headers")
    void publicPath_withoutHeaders_returns200() throws Exception {
        mockMvc.perform(get(SecuredTestController.PUBLIC_PATH)).andExpect(status().isOk());
    }

    @Test
    @DisplayName("An X-Request-Id outside the contract format does not block the request")
    void adminOnly_withInvalidRequestId_stillReturns200() throws Exception {
        mockMvc.perform(get(SecuredTestController.ADMIN_ONLY_PATH)
                        .header("X-Principal-Type", "user")
                        .header("X-User-Id", "c0c5941e-b886-5f54-944d-cad965f6909f")
                        .header("X-User-Roles", "ADMIN")
                        .header("X-Request-Id", "bad id <script>"))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("A PROFESSOR identity reads parameters through PARAMETER_READERS")
    void parameterReaders_withProfessorRole_returns200() throws Exception {
        mockMvc.perform(get(SecuredTestController.PARAMETER_READERS_PATH)
                        .header("X-Principal-Type", "user")
                        .header("X-User-Id", "ea1f484e-7d18-5547-a4f6-91f4c53d0bb2")
                        .header("X-User-Roles", "PROFESSOR"))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("A STUDENT identity cannot read parameters through PARAMETER_READERS")
    void parameterReaders_withStudentRole_returns403() throws Exception {
        mockMvc.perform(get(SecuredTestController.PARAMETER_READERS_PATH)
                        .header("X-Principal-Type", "user")
                        .header("X-User-Id", "acbd9131-0977-5d4b-8ad6-6dff310c7c03")
                        .header("X-User-Roles", "STUDENT"))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("A service declaring MS and the read scope reads parameters through PARAMETER_READERS")
    void parameterReaders_withServiceRoleAndScope_returns200() throws Exception {
        mockMvc.perform(get(SecuredTestController.PARAMETER_READERS_PATH)
                        .header("X-Principal-Type", "service")
                        .header("X-Service-Id", "challenge-service")
                        .header("X-Service-Scopes", "MS,READ_PARAMS"))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("A service with the read scope but without the MS role is rejected by PARAMETER_READERS")
    void parameterReaders_withScopeButWithoutServiceRole_returns403() throws Exception {
        mockMvc.perform(get(SecuredTestController.PARAMETER_READERS_PATH)
                        .header("X-Principal-Type", "service")
                        .header("X-Service-Id", "challenge-service")
                        .header("X-Service-Scopes", "READ_PARAMS"))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("A service declaring MS and the bare platform scope reads parameters through PARAMETER_READERS")
    void parameterReaders_withServiceRoleAndPlatformScope_returns200() throws Exception {
        mockMvc.perform(get(SecuredTestController.PARAMETER_READERS_PATH)
                        .header("X-Principal-Type", "service")
                        .header("X-Service-Id", "engine-challenge")
                        .header("X-Service-Scopes", "MS,backoffice.parameters.read"))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("A service with the bare platform scope but without the MS role is rejected by PARAMETER_READERS")
    void parameterReaders_withPlatformScopeButWithoutServiceRole_returns403() throws Exception {
        mockMvc.perform(get(SecuredTestController.PARAMETER_READERS_PATH)
                        .header("X-Principal-Type", "service")
                        .header("X-Service-Id", "engine-challenge")
                        .header("X-Service-Scopes", "backoffice.parameters.read"))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("A role outside the closed contract with T01 is discarded, leaving no valid identity")
    void adminOnly_withUnrecognizedRole_returns401() throws Exception {
        mockMvc.perform(get(SecuredTestController.ADMIN_ONLY_PATH)
                        .header("X-Principal-Type", "user")
                        .header("X-User-Id", "839ebd60-e192-525e-bbe0-246d3034e8c2")
                        .header("X-User-Roles", "SUPERUSER"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("A user identity mixing a valid and an unrecognized role keeps the valid one")
    void adminOnly_withMixedRoles_keepsTheAllowedRole() throws Exception {
        mockMvc.perform(get(SecuredTestController.ADMIN_ONLY_PATH)
                        .header("X-Principal-Type", "user")
                        .header("X-User-Id", "e626cd30-8115-535f-9c30-9dfda9be3d29")
                        .header("X-User-Roles", "SUPERUSER,ADMIN"))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("A service principal with the allowed scope reaches the scope-protected endpoint")
    void serviceScope_withAllowedScope_returns200() throws Exception {
        mockMvc.perform(get(SecuredTestController.SERVICE_SCOPE_PATH)
                        .header("X-Principal-Type", "service")
                        .header("X-Service-Id", "svc-reports")
                        .header("X-Service-Scopes", "MS,READ_PARAMS"))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("A service principal without the required scope is rejected")
    void serviceScope_withoutAllowedScope_returns403() throws Exception {
        mockMvc.perform(get(SecuredTestController.SERVICE_SCOPE_PATH)
                        .header("X-Principal-Type", "service")
                        .header("X-Service-Id", "svc-reports")
                        .header("X-Service-Scopes", "MS,WRITE_EVERYTHING"))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("A PROFESSOR identity reads the real parameters catalog through the Gateway filter")
    void parametersCatalog_withProfessorRole_returns200() throws Exception {
        when(parameterService.findAll()).thenReturn(List.of());

        mockMvc.perform(get(parametersPath())
                        .header("X-Principal-Type", "user")
                        .header("X-User-Id", "ea1f484e-7d18-5547-a4f6-91f4c53d0bb2")
                        .header("X-User-Roles", "PROFESSOR"))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("A STUDENT identity is rejected from the real parameters catalog")
    void parametersCatalog_withStudentRole_returns403() throws Exception {
        mockMvc.perform(get(parametersPath())
                        .header("X-Principal-Type", "user")
                        .header("X-User-Id", "acbd9131-0977-5d4b-8ad6-6dff310c7c03")
                        .header("X-User-Roles", "STUDENT"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(parameterService);
    }

    @Test
    @DisplayName("A service declaring MS and the read scope reads the real parameters catalog")
    void parametersCatalog_withServiceRoleAndScope_returns200() throws Exception {
        when(parameterService.findAll()).thenReturn(List.of());

        mockMvc.perform(get(parametersPath())
                        .header("X-Principal-Type", "service")
                        .header("X-Service-Id", "challenge-service")
                        .header("X-Service-Scopes", "MS,READ_PARAMS"))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("A service with the read scope but without MS is rejected from the real parameters catalog")
    void parametersCatalog_withScopeButWithoutServiceRole_returns403() throws Exception {
        mockMvc.perform(get(parametersPath())
                        .header("X-Principal-Type", "service")
                        .header("X-Service-Id", "challenge-service")
                        .header("X-Service-Scopes", "READ_PARAMS"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(parameterService);
    }

    @Test
    @DisplayName("An unknown principal type is treated as unauthenticated")
    void adminOnly_withUnknownPrincipalType_returns401() throws Exception {
        mockMvc.perform(get(SecuredTestController.ADMIN_ONLY_PATH)
                        .header("X-Principal-Type", "robot")
                        .header("X-User-Id", "839ebd60-e192-525e-bbe0-246d3034e8c2")
                        .header("X-User-Roles", "ADMIN"))
                .andExpect(status().isUnauthorized());
    }
}
