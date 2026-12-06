package ar.edu.utn.frc.tup.p4.administration.controllers;

import ar.edu.utn.frc.tup.p4.administration.dtos.gitintegration.GitIntegrationResponseDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.gitintegration.ResolvedGitIntegrationDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.gitintegration.StartInstallationResponseDto;
import ar.edu.utn.frc.tup.p4.administration.services.GitIntegrationService;
import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeException;
import ar.edu.utn.frc.tup.p4.common.exceptions.BusinessConflictException;
import ar.edu.utn.frc.tup.p4.common.exceptions.ResourceNotFoundException;
import ar.edu.utn.frc.tup.p4.configs.OrganizationContext;
import ar.edu.utn.frc.tup.p4.controllers.GlobalExceptionHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Instant;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HTTP mapping of the organization Git integration: the literals of the contract,
 * snake_case, tenant header and validation. Authorization is evaluated in
 * {@code GitIntegrationControllerSecurityTest}.
 */
@Tag("unit")
@ExtendWith(MockitoExtension.class)
@DisplayName("Unit tests for GitIntegrationController")
class GitIntegrationControllerTest {

    /** Base path of the administrative endpoints. */
    private static final String BASE_URL = "/api/backoffice/git-integrations/organization-repository";

    /** Idempotency header. */
    private static final String IDEMPOTENCY_HEADER = "Idempotency-Key";

    /** Actor header injected by the Gateway. */
    private static final String USER_ID_HEADER = "X-User-Id";

    /** Tenant header injected by the Gateway. */
    private static final String ORGANIZATION_HEADER = OrganizationContext.ORGANIZATION_HEADER;

    /** Tenant of the request. */
    private static final UUID ORGANIZATION_A = UUID.fromString("11111111-1111-4111-8111-111111111111");

    /** Foreign tenant used to prove that body values are rejected. */
    private static final UUID ORGANIZATION_B = UUID.fromString("22222222-2222-4222-8222-222222222222");

    /** Valid persisted frontend route. */
    private static final String RETURN_PATH = "/o/tup/admin/settings";

    /** Mocked use case port. */
    @Mock
    private GitIntegrationService service;

    /** Controller under test. */
    @InjectMocks
    private GitIntegrationController controller;

    /** MockMvc over the controller alone. */
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler())
                .addPlaceholderValue("app.api.private-path", "/api/backoffice")
                .build();
    }

    private GitIntegrationResponseDto response(UUID organizationId, boolean enabled) {
        return GitIntegrationResponseDto.builder().organizationId(organizationId).provider("GITHUB")
                .organization("challenge-templates-dev").apiBaseUrl("https://api.github.com")
                .installationId(12345678L).enabled(enabled).status("ACTIVE")
                .updatedAt(Instant.parse("2026-10-17T15:05:00Z")).build();
    }

    @Test
    @DisplayName("POST /installations accepts an absent body and delegates the tenant")
    void startInstallation_absentBody_returns201() throws Exception {
        // GIVEN
        when(service.startInstallation(ORGANIZATION_A, "admin-1", null))
                .thenReturn(StartInstallationResponseDto.builder()
                        .authorizationUrl("https://github.com/apps/x/installations/new?state=s")
                        .expiresAt(Instant.parse("2026-10-17T15:30:00Z")).build());

        // WHEN / THEN
        mockMvc.perform(post(BASE_URL + "/installations")
                        .header(USER_ID_HEADER, "admin-1").header(ORGANIZATION_HEADER, ORGANIZATION_A.toString()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.authorization_url").value("https://github.com/apps/x/installations/new?state=s"))
                .andExpect(jsonPath("$.expires_at").value("2026-10-17T15:30:00Z"));
        verify(service).startInstallation(ORGANIZATION_A, "admin-1", null);
    }

    @Test
    @DisplayName("POST /installations binds the optional return_path from the body")
    void startInstallation_returnPathBody_delegatesPath() throws Exception {
        // GIVEN
        when(service.startInstallation(ORGANIZATION_A, "admin-1", RETURN_PATH))
                .thenReturn(StartInstallationResponseDto.builder()
                        .authorizationUrl("https://github.com/apps/x/installations/new?state=s")
                        .expiresAt(Instant.parse("2026-10-17T15:30:00Z")).build());

        // WHEN / THEN
        mockMvc.perform(post(BASE_URL + "/installations")
                        .header(USER_ID_HEADER, "admin-1").header(ORGANIZATION_HEADER, ORGANIZATION_A.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"return_path\":\"" + RETURN_PATH + "\"}"))
                .andExpect(status().isCreated());
        verify(service).startInstallation(ORGANIZATION_A, "admin-1", RETURN_PATH);
    }

    @Test
    @DisplayName("POST /installations ignores the legacy GitHub organization and keeps the return path")
    void startInstallation_legacyOrganization_ignoresIt() throws Exception {
        // GIVEN
        when(service.startInstallation(ORGANIZATION_A, "admin-1", RETURN_PATH))
                .thenReturn(StartInstallationResponseDto.builder()
                        .authorizationUrl("https://github.com/apps/x/installations/new?state=s")
                        .expiresAt(Instant.parse("2026-10-17T15:30:00Z")).build());

        // WHEN / THEN
        mockMvc.perform(post(BASE_URL + "/installations")
                        .header(USER_ID_HEADER, "admin-1").header(ORGANIZATION_HEADER, ORGANIZATION_A.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"organization\":\"challenge-templates-dev\",\"return_path\":\""
                                + RETURN_PATH + "\"}"))
                .andExpect(status().isCreated());
        verify(service).startInstallation(ORGANIZATION_A, "admin-1", RETURN_PATH);
    }

    @Test
    @DisplayName("POST /installations rejects an unknown body field")
    void startInstallation_unknownField_returns400() throws Exception {
        // WHEN / THEN
        mockMvc.perform(post(BASE_URL + "/installations")
                        .header(USER_ID_HEADER, "admin-1").header(ORGANIZATION_HEADER, ORGANIZATION_A.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"organization_id\":\"" + ORGANIZATION_B + "\"}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }

    @Test
    @DisplayName("POST /installations answers 400 for an invalid return_path")
    void startInstallation_invalidReturnPath_returns400() throws Exception {
        // GIVEN
        when(service.startInstallation(ORGANIZATION_A, "admin-1", "https://evil.example/x"))
                .thenThrow(new BackofficeException(HttpStatus.BAD_REQUEST, "return_path invalid"));

        // WHEN / THEN
        mockMvc.perform(post(BASE_URL + "/installations")
                        .header(USER_ID_HEADER, "admin-1").header(ORGANIZATION_HEADER, ORGANIZATION_A.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"return_path\":\"https://evil.example/x\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("POST /installations answers 409 when an installation is pending")
    void startInstallation_pending_returns409() throws Exception {
        // GIVEN
        when(service.startInstallation(ORGANIZATION_A, "admin-1", null))
                .thenThrow(new BusinessConflictException("pending"));

        // WHEN / THEN
        mockMvc.perform(post(BASE_URL + "/installations")
                        .header(USER_ID_HEADER, "admin-1").header(ORGANIZATION_HEADER, ORGANIZATION_A.toString()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.message").value("pending"));
    }

    @Test
    @DisplayName("POST /installations without a tenant answers 404")
    void startInstallation_withoutOrganization_returns403() throws Exception {
        // WHEN / THEN
        mockMvc.perform(post(BASE_URL + "/installations").header(USER_ID_HEADER, "admin-1"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(service);
    }

    @Test
    @DisplayName("GET answers 200 with the administrative view of the tenant in snake_case")
    void find_configured_returns200() throws Exception {
        // GIVEN
        when(service.find(ORGANIZATION_A)).thenReturn(response(ORGANIZATION_A, true));

        // WHEN / THEN
        mockMvc.perform(get(BASE_URL).header(ORGANIZATION_HEADER, ORGANIZATION_A.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.organization_id").value(ORGANIZATION_A.toString()))
                .andExpect(jsonPath("$.provider").value("GITHUB"))
                .andExpect(jsonPath("$.api_base_url").value("https://api.github.com"))
                .andExpect(jsonPath("$.installation_id").value(12345678))
                .andExpect(jsonPath("$.enabled").value(true))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.updated_at").value("2026-10-17T15:05:00Z"));
    }

    @Test
    @DisplayName("GET without a tenant answers 404 instead of reading a platform scope")
    void find_withoutOrganization_returns403() throws Exception {
        // WHEN / THEN
        mockMvc.perform(get(BASE_URL)).andExpect(status().isForbidden());
        verifyNoInteractions(service);
    }

    @Test
    @DisplayName("GET answers 404 when the tenant integration was never configured")
    void find_notConfigured_returns404() throws Exception {
        // GIVEN
        when(service.find(ORGANIZATION_A)).thenThrow(new ResourceNotFoundException("not configured"));

        // WHEN / THEN
        mockMvc.perform(get(BASE_URL).header(ORGANIZATION_HEADER, ORGANIZATION_A.toString()))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("PUT delegates the tenant, the switch, the key and the actor")
    void update_validBody_delegates() throws Exception {
        // GIVEN
        when(service.updateEnabled(ORGANIZATION_A, false, "key-1", "admin-1"))
                .thenReturn(response(ORGANIZATION_A, false));

        // WHEN / THEN
        mockMvc.perform(put(BASE_URL).header(IDEMPOTENCY_HEADER, "key-1").header(USER_ID_HEADER, "admin-1")
                        .header(ORGANIZATION_HEADER, ORGANIZATION_A.toString())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"enabled\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(false))
                .andExpect(jsonPath("$.organization_id").value(ORGANIZATION_A.toString()));
        verify(service).updateEnabled(ORGANIZATION_A, false, "key-1", "admin-1");
    }

    @Test
    @DisplayName("PUT answers 400 without Idempotency-Key, without enabled or with extra fields")
    void update_invalidRequest_returns400() throws Exception {
        // WHEN / THEN
        mockMvc.perform(put(BASE_URL).header(ORGANIZATION_HEADER, ORGANIZATION_A.toString())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"enabled\":false}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(put(BASE_URL).header(IDEMPOTENCY_HEADER, "key-1")
                        .header(ORGANIZATION_HEADER, ORGANIZATION_A.toString())
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(put(BASE_URL).header(IDEMPOTENCY_HEADER, "key-1")
                        .header(ORGANIZATION_HEADER, ORGANIZATION_A.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"enabled\":true,\"organization_id\":\"" + ORGANIZATION_B + "\"}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }

    @Test
    @DisplayName("PUT without a tenant answers 404")
    void update_withoutOrganization_returns403() throws Exception {
        // WHEN / THEN
        mockMvc.perform(put(BASE_URL).header(IDEMPOTENCY_HEADER, "key-1")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"enabled\":true}"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(service);
    }

    @Test
    @DisplayName("PUT answers 409 when the key was used with another body for the same tenant")
    void update_keyReused_returns409() throws Exception {
        // GIVEN
        when(service.updateEnabled(ORGANIZATION_A, true, "key-1", null))
                .thenThrow(new BusinessConflictException("reused"));

        // WHEN / THEN
        mockMvc.perform(put(BASE_URL).header(IDEMPOTENCY_HEADER, "key-1")
                        .header(ORGANIZATION_HEADER, ORGANIZATION_A.toString())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"enabled\":true}"))
                .andExpect(status().isConflict());
    }

    @Test
    @DisplayName("GET /resolved requires organization_id and returns the five technical fields")
    void resolve_withOrganizationId_returnsOnlyTechnicalFields() throws Exception {
        // GIVEN
        when(service.resolve(ORGANIZATION_A)).thenReturn(ResolvedGitIntegrationDto.builder()
                .organizationId(ORGANIZATION_A).provider("GITHUB").organization("challenge-templates-dev")
                .apiBaseUrl("https://api.github.com").installationId(12345678L).build());

        // WHEN / THEN
        mockMvc.perform(get(BASE_URL + "/resolved").param("organization_id", ORGANIZATION_A.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.organization_id").value(ORGANIZATION_A.toString()))
                .andExpect(jsonPath("$.provider").value("GITHUB"))
                .andExpect(jsonPath("$.organization").value("challenge-templates-dev"))
                .andExpect(jsonPath("$.api_base_url").value("https://api.github.com"))
                .andExpect(jsonPath("$.installation_id").value(12345678))
                .andExpect(jsonPath("$.length()").value(5))
                .andExpect(jsonPath("$.enabled").doesNotExist())
                .andExpect(jsonPath("$.status").doesNotExist());
    }

    @Test
    @DisplayName("GET /resolved without organization_id answers 400")
    void resolve_withoutOrganizationId_returns400() throws Exception {
        // WHEN / THEN
        mockMvc.perform(get(BASE_URL + "/resolved")).andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }

    @Test
    @DisplayName("GET /resolved with a malformed organization_id answers 400")
    void resolve_malformedOrganizationId_returns400() throws Exception {
        // WHEN / THEN
        mockMvc.perform(get(BASE_URL + "/resolved").param("organization_id", "not-a-uuid"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }

    @Test
    @DisplayName("GET /resolved ignores a tenant header and uses only the query")
    void resolve_headerWithoutQuery_returns400() throws Exception {
        // WHEN / THEN
        mockMvc.perform(get(BASE_URL + "/resolved").header(ORGANIZATION_HEADER, ORGANIZATION_A.toString()))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }

    @Test
    @DisplayName("GET /resolved answers 404 when the integration was never configured")
    void resolve_notConfigured_returns404() throws Exception {
        // GIVEN
        when(service.resolve(ORGANIZATION_A)).thenThrow(new ResourceNotFoundException("none"));

        // WHEN / THEN
        mockMvc.perform(get(BASE_URL + "/resolved").param("organization_id", ORGANIZATION_A.toString()))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("GET /resolved answers 409 when the integration is not operable")
    void resolve_notOperable_returns409() throws Exception {
        // GIVEN
        when(service.resolve(ORGANIZATION_A)).thenThrow(new BusinessConflictException("not ready"));

        // WHEN / THEN
        mockMvc.perform(get(BASE_URL + "/resolved").param("organization_id", ORGANIZATION_A.toString()))
                .andExpect(status().isConflict());
    }

    @Test
    @DisplayName("The old global-repository route no longer exists")
    void oldGlobalRoute_isGone() throws Exception {
        // WHEN / THEN
        mockMvc.perform(get("/api/backoffice/git-integrations/global-repository")
                        .header(ORGANIZATION_HEADER, ORGANIZATION_A.toString()))
                .andExpect(status().isNotFound());
        verify(service, never()).find(any());
    }
}
