package ar.edu.utn.frc.tup.p4.administration.controllers;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.administration.dtos.gitintegration.VerifiedGitInstallationDto;
import ar.edu.utn.frc.tup.p4.administration.services.GitInstallationVerifier;
import ar.edu.utn.frc.tup.p4.administration.services.impl.InstallationStateCodec;
import ar.edu.utn.frc.tup.p4.configs.OrganizationContext;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestConstructor;
import org.springframework.test.context.TestConstructor.AutowireMode;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.net.URI;
import java.sql.Timestamp;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end HTTP proof of the organization Git integration over a real
 * PostgreSQL migrated by Flyway: A/B isolation, resolver scope, idempotency
 * per tenant, persisted callback route and a session of B that cannot change A.
 */
@Tag("integration")
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = {
        "app.api.private-path=/api/backoffice",
        "app.api.public-path=/api/backoffice/public",
        "app.git-integration.app-slug=test-app",
        "app.git-integration.frontend-return-url=https://front.example",
        "app.git-integration.course-callback-url=https://course.example/callback"
})
@TestPropertySource(properties = {
        "spring.jpa.hibernate.ddl-auto=none",
        "spring.jpa.database-platform=org.hibernate.dialect.PostgreSQLDialect",
        "spring.flyway.enabled=true",
        "spring.flyway.schemas=administration,reporting",
        "spring.flyway.default-schema=administration"
})
@TestConstructor(autowireMode = AutowireMode.ALL)
@DisplayName("Organization Git integration endpoints on PostgreSQL")
class OrganizationGitIntegrationEndpointsIntegrationTest {

    /** Base path of the administrative endpoints. */
    private static final String BASE_URL = "/api/backoffice/git-integrations/organization-repository";

    /** Exact M2M scope of the resolver. */
    private static final String NEW_SCOPE = "backoffice.git.organization-repository.read";

    /** Removed singleton scope, used as a negative case. */
    private static final String OLD_SCOPE = "backoffice.git.global-repository.read";

    /** Route persisted by organization A. */
    private static final String RETURN_PATH = "/o/tup/admin/settings";

    /** Route persisted by organization B. */
    private static final String OTHER_RETURN_PATH = "/o/other/admin/settings";

    /** First organization of the isolation proof. */
    private static final UUID ORGANIZATION_A = TestOrganizations.ORGANIZATION_ID;

    /** Second organization of the isolation proof. */
    private static final UUID ORGANIZATION_B = TestOrganizations.OTHER_ORGANIZATION_ID;

    /** Installation linked by organization A. */
    private static final long INSTALLATION_A = 7001L;

    /** Installation linked by organization B. */
    private static final long INSTALLATION_B = 7002L;

    /** New installation after reconnecting organization A. */
    private static final long INSTALLATION_RECONNECTED = 7003L;

    /** Real PostgreSQL migrated by Flyway. */
    @Container
    @ServiceConnection
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16-alpine")
            .withDatabaseName("backoffice_db")
            .withUsername("backoffice")
            .withPassword("backoffice");

    /** Web context used to build the real security chain. */
    private final WebApplicationContext webApplicationContext;

    /** Direct SQL used for fixtures and postconditions. */
    private final JdbcTemplate jdbcTemplate;

    /** JSON reader of the responses. */
    private final ObjectMapper objectMapper;

    /** Codec used to build a well-formed legacy state. */
    private final InstallationStateCodec stateCodec;

    /** Remote verifier replaced by a controlled double. */
    @MockitoBean
    private GitInstallationVerifier verifier;

    /** HTTP client over the real context. */
    private MockMvc mockMvc;

    OrganizationGitIntegrationEndpointsIntegrationTest(WebApplicationContext webApplicationContext,
            JdbcTemplate jdbcTemplate, ObjectMapper objectMapper, InstallationStateCodec stateCodec) {
        this.webApplicationContext = webApplicationContext;
        this.jdbcTemplate = jdbcTemplate;
        this.objectMapper = objectMapper;
        this.stateCodec = stateCodec;
    }

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .build();
        jdbcTemplate.update("DELETE FROM administration.git_installation_flow");
        jdbcTemplate.update("DELETE FROM administration.git_integration");
        jdbcTemplate.update("DELETE FROM administration.git_integration_idempotency");
        when(verifier.verify(INSTALLATION_A))
                .thenReturn(new VerifiedGitInstallationDto(INSTALLATION_A, "challenge-templates-dev", "Organization"));
        when(verifier.verify(INSTALLATION_B))
                .thenReturn(new VerifiedGitInstallationDto(INSTALLATION_B, "challenge-templates-dev", "Organization"));
        when(verifier.verify(INSTALLATION_RECONNECTED)).thenReturn(
                new VerifiedGitInstallationDto(INSTALLATION_RECONNECTED, "challenge-templates-dev", "Organization"));
    }

    private static MockHttpServletRequestBuilder asAdmin(MockHttpServletRequestBuilder builder, UUID organizationId) {
        return builder.contentType(MediaType.APPLICATION_JSON)
                .header("X-Principal-Type", "user")
                .header("X-User-Id", UUID.nameUUIDFromBytes(
                        ("admin-" + organizationId).getBytes(StandardCharsets.UTF_8)).toString())
                .header("X-User-Roles", "ADMIN")
                .header(OrganizationContext.ORGANIZATION_HEADER, organizationId.toString());
    }

    private static MockHttpServletRequestBuilder asService(MockHttpServletRequestBuilder builder, String scope) {
        return builder.header("X-Principal-Type", "service")
                .header("X-Service-Id", "practical-challenge-service")
                .header("X-Service-Scopes", "MS," + scope);
    }

    private String startInstallation(UUID organizationId, String returnPath) throws Exception {
        MvcResult result = mockMvc.perform(asAdmin(post(BASE_URL + "/installations"), organizationId)
                        .content("{\"return_path\":\"" + returnPath + "\"}"))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString());
        String authorizationUrl = body.get("authorization_url").asText();
        return URI.create(authorizationUrl).getQuery().replace("state=", "");
    }

    private void complete(UUID organizationId, String state, long installationId) throws Exception {
        mockMvc.perform(get("/api/backoffice/public/git-integrations/github/callback")
                        .param("state", state)
                        .param("installation_id", String.valueOf(installationId))
                        .header(OrganizationContext.ORGANIZATION_HEADER, organizationId.toString()))
                .andExpect(status().isFound());
    }

    @Test
    @DisplayName("A and B persist independent integrations and never see each other")
    void installations_twoOrganizations_areIsolated() throws Exception {
        // GIVEN
        String stateA = startInstallation(ORGANIZATION_A, RETURN_PATH);
        String stateB = startInstallation(ORGANIZATION_B, OTHER_RETURN_PATH);

        // WHEN
        complete(ORGANIZATION_A, stateA, INSTALLATION_A);
        complete(ORGANIZATION_B, stateB, INSTALLATION_B);

        // THEN
        mockMvc.perform(asAdmin(get(BASE_URL), ORGANIZATION_A))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.organization_id").value(ORGANIZATION_A.toString()))
                .andExpect(jsonPath("$.installation_id").value(INSTALLATION_A));
        mockMvc.perform(asAdmin(get(BASE_URL), ORGANIZATION_B))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.organization_id").value(ORGANIZATION_B.toString()))
                .andExpect(jsonPath("$.installation_id").value(INSTALLATION_B));
    }

    @Test
    @DisplayName("The callback uses the route persisted for A even when the browser session is B")
    void callback_sessionB_keepsThePersistedRouteOfA() throws Exception {
        // GIVEN
        String stateA = startInstallation(ORGANIZATION_A, RETURN_PATH);

        // WHEN
        MvcResult result = mockMvc.perform(get("/api/backoffice/public/git-integrations/github/callback")
                        .param("state", stateA)
                        .param("installation_id", String.valueOf(INSTALLATION_A))
                        .header("X-Principal-Type", "user")
                        .header("X-User-Id", "admin-b")
                        .header("X-User-Roles", "ADMIN")
                        .header(OrganizationContext.ORGANIZATION_HEADER, ORGANIZATION_B.toString()))
                .andExpect(status().isFound())
                .andReturn();

        // THEN
        String location = result.getResponse().getHeader("Location");
        assertEquals("https://front.example" + RETURN_PATH + "?result=installation_completed", location);
        assertFalse(location.contains(OTHER_RETURN_PATH));
        mockMvc.perform(asAdmin(get(BASE_URL), ORGANIZATION_A))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.installation_id").value(INSTALLATION_A));
        mockMvc.perform(asAdmin(get(BASE_URL), ORGANIZATION_B)).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("The resolver uses only the UUID query and rejects the old scope")
    void resolver_usesQueryTenantAndRejectsOldScope() throws Exception {
        // GIVEN
        complete(ORGANIZATION_A, startInstallation(ORGANIZATION_A, RETURN_PATH), INSTALLATION_A);

        // WHEN / THEN
        mockMvc.perform(asService(get(BASE_URL + "/resolved"), NEW_SCOPE)
                        .param("organization_id", ORGANIZATION_A.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.organization_id").value(ORGANIZATION_A.toString()))
                .andExpect(jsonPath("$.installation_id").value(INSTALLATION_A));
        mockMvc.perform(asService(get(BASE_URL + "/resolved"), OLD_SCOPE)
                        .param("organization_id", ORGANIZATION_A.toString()))
                .andExpect(status().isForbidden());
        mockMvc.perform(asService(get(BASE_URL + "/resolved"), NEW_SCOPE)
                        .param("organization_id", ORGANIZATION_B.toString()))
                .andExpect(status().isNotFound());
        mockMvc.perform(asService(get(BASE_URL + "/resolved"), NEW_SCOPE)
                        .header(OrganizationContext.ORGANIZATION_HEADER, ORGANIZATION_A.toString()))
                .andExpect(status().isBadRequest());
        mockMvc.perform(asService(get(BASE_URL + "/resolved"), NEW_SCOPE)
                        .param("organization_id", "not-a-uuid"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("The same Idempotency-Key in A and B never shares a result")
    void idempotency_sameKeyTwoOrganizations_isIndependent() throws Exception {
        // GIVEN
        complete(ORGANIZATION_A, startInstallation(ORGANIZATION_A, RETURN_PATH), INSTALLATION_A);
        complete(ORGANIZATION_B, startInstallation(ORGANIZATION_B, OTHER_RETURN_PATH), INSTALLATION_B);

        // WHEN
        mockMvc.perform(asAdmin(put(BASE_URL), ORGANIZATION_A).header("Idempotency-Key", "same-key")
                        .content("{\"enabled\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.organization_id").value(ORGANIZATION_A.toString()))
                .andExpect(jsonPath("$.enabled").value(false));
        mockMvc.perform(asAdmin(put(BASE_URL), ORGANIZATION_B).header("Idempotency-Key", "same-key")
                        .content("{\"enabled\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.organization_id").value(ORGANIZATION_B.toString()))
                .andExpect(jsonPath("$.enabled").value(false));

        // THEN
        mockMvc.perform(asAdmin(put(BASE_URL), ORGANIZATION_A).header("Idempotency-Key", "same-key")
                        .content("{\"enabled\":true}"))
                .andExpect(status().isConflict());
        mockMvc.perform(asAdmin(put(BASE_URL), ORGANIZATION_B).header("Idempotency-Key", "same-key")
                        .content("{\"enabled\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(false));
    }

    @Test
    @DisplayName("An invalid return_path is rejected and creates no flow")
    void startInstallation_invalidReturnPath_returnsBadRequest() throws Exception {
        // WHEN / THEN
        mockMvc.perform(asAdmin(post(BASE_URL + "/installations"), ORGANIZATION_A)
                        .content("{\"return_path\":\"https://evil.example/o/tup/admin/settings\"}"))
                .andExpect(status().isBadRequest());
        assertEquals(0, jdbcTemplate.queryForObject(
                "SELECT count(*) FROM administration.git_installation_flow", Integer.class).intValue());
    }

    @Test
    @DisplayName("A replayed callback cannot complete twice")
    void callback_replay_isRejected() throws Exception {
        // GIVEN
        String state = startInstallation(ORGANIZATION_A, RETURN_PATH);
        complete(ORGANIZATION_A, state, INSTALLATION_A);

        // WHEN / THEN the state is refused but the persisted route still answers safely
        MvcResult result = mockMvc.perform(get("/api/backoffice/public/git-integrations/github/callback")
                        .param("state", state)
                        .param("installation_id", String.valueOf(INSTALLATION_A)))
                .andExpect(status().isFound())
                .andReturn();
        assertTrue(result.getResponse().getHeader("Location").endsWith("?result=invalid_or_expired_state"));
    }

    @Test
    @DisplayName("A callback cannot link an installation already owned by another organization")
    void callback_installationAlreadyLinkedToAnotherOrganization_isRejected() throws Exception {
        // GIVEN
        complete(ORGANIZATION_A, startInstallation(ORGANIZATION_A, RETURN_PATH), INSTALLATION_A);
        String stateB = startInstallation(ORGANIZATION_B, OTHER_RETURN_PATH);

        // WHEN / THEN
        MvcResult result = mockMvc.perform(get("/api/backoffice/public/git-integrations/github/callback")
                        .param("state", stateB)
                        .param("installation_id", String.valueOf(INSTALLATION_A)))
                .andExpect(status().isFound())
                .andReturn();
        assertTrue(result.getResponse().getHeader("Location").endsWith("?result=installation_failed"));
        assertEquals(1, jdbcTemplate.queryForObject(
                "SELECT count(*) FROM administration.git_integration", Integer.class).intValue());
        assertEquals(ORGANIZATION_A.toString(), jdbcTemplate.queryForObject(
                "SELECT organization_id::text FROM administration.git_integration WHERE installation_id = ?",
                String.class, INSTALLATION_A));
        assertEquals(0, jdbcTemplate.queryForObject(
                "SELECT count(*) FROM administration.git_integration WHERE organization_id = ?",
                Integer.class, ORGANIZATION_B).intValue());
    }

    @Test
    @DisplayName("An archived legacy state is invalid, is not forwarded and changes no integration")
    void callback_archivedLegacyState_isInvalidAndChangesNothing() throws Exception {
        // GIVEN
        String legacyState = stateCodec.generate();
        jdbcTemplate.update("INSERT INTO administration.git_installation_flow_legacy "
                        + "(id, integration_scope, requested_organization, state_hash, requested_by, expires_at, consumed_at) "
                        + "VALUES (?, 'GLOBAL_REPOSITORY', 'Plataforma-Unificada-TPI', ?, 'legacy-admin', "
                        + "now() + interval '15 minutes', NULL)",
                UUID.randomUUID(), stateCodec.hash(legacyState));

        // WHEN / THEN it is recognized as own archived history, so it is not dispatched to Courses
        mockMvc.perform(get("/api/backoffice/public/git-integrations/github/callback")
                        .param("state", legacyState)
                        .param("installation_id", String.valueOf(INSTALLATION_A))
                        .header(OrganizationContext.ORGANIZATION_HEADER, ORGANIZATION_B.toString()))
                .andExpect(status().isConflict())
                .andExpect(header().doesNotExist("Location"));
        assertEquals(0, jdbcTemplate.queryForObject(
                "SELECT count(*) FROM administration.git_integration", Integer.class).intValue());
        assertNull(jdbcTemplate.queryForObject(
                "SELECT consumed_at FROM administration.git_installation_flow_legacy WHERE state_hash = ?",
                Timestamp.class, stateCodec.hash(legacyState)), "Archived pending must stay unconsumed");
    }

    @Test
    @DisplayName("A foreign state is still forwarded to the Courses callback")
    void callback_foreignState_isForwardedToCourses() throws Exception {
        // WHEN / THEN
        MvcResult result = mockMvc.perform(get("/api/backoffice/public/git-integrations/github/callback")
                        .param("state", "foreign-state")
                        .param("installation_id", String.valueOf(INSTALLATION_A)))
                .andExpect(status().isFound())
                .andReturn();
        String location = result.getResponse().getHeader("Location");
        assertNotNull(location);
        assertTrue(location.startsWith("https://course.example/callback?"));
    }

    @Test
    @DisplayName("A reconnection of A does not touch B")
    void reconnection_A_doesNotTouchB() throws Exception {
        // GIVEN
        complete(ORGANIZATION_A, startInstallation(ORGANIZATION_A, RETURN_PATH), INSTALLATION_A);
        complete(ORGANIZATION_B, startInstallation(ORGANIZATION_B, OTHER_RETURN_PATH), INSTALLATION_B);

        // WHEN
        complete(ORGANIZATION_A, startInstallation(ORGANIZATION_A, RETURN_PATH), INSTALLATION_RECONNECTED);

        // THEN
        mockMvc.perform(asAdmin(get(BASE_URL), ORGANIZATION_A))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.installation_id").value(INSTALLATION_RECONNECTED));
        mockMvc.perform(asAdmin(get(BASE_URL), ORGANIZATION_B))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.installation_id").value(INSTALLATION_B));
    }
}
