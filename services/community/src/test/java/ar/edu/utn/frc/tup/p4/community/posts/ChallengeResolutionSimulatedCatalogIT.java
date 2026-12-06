package ar.edu.utn.frc.tup.p4.community.posts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.community.cohorts.services.CohortMembershipPort;
import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.community.support.AbstractRealClientsIntegrationTest;
import ar.edu.utn.frc.tup.p4.community.support.IdentityRequests;
import ar.edu.utn.frc.tup.p4.community.support.challenges.ChallengeCatalogSimulator;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.json.JsonMapper;

/**
 * Pruebas de integración end-to-end con catálogo remoto simulado a nivel HTTP.
 */
@SuppressWarnings("PMD.CommentSize")
class ChallengeResolutionSimulatedCatalogIT extends AbstractRealClientsIntegrationTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String CATALOG_AUDIENCE = "engine-challenge-service";
    private static final String CATALOG_SCOPE = "challenges.catalog.read";
    private static final String SERVICE_TOKEN = "valid-simulated-service-token";

    private static final ChallengeCatalogSimulator SIMULATOR = new ChallengeCatalogSimulator();

    static {
        SIMULATOR.start();
    }

    @DynamicPropertySource
    static void configureGatewayUrl(final DynamicPropertyRegistry registry) {
        registry.add("app.gateway-url", SIMULATOR::baseUrl);
    }

    @MockitoBean
    private CohortMembershipPort membership;

    @MockitoBean
    private ServiceTokenProvider serviceTokenProvider;

    private final UUID userId = UUID.randomUUID();
    private final UUID teacherId = UUID.randomUUID();
    private final UUID challengeId = UUID.randomUUID();
    private UUID cohortId;
    private UUID forumId;

    @AfterAll
    static void stopSimulator() {
        SIMULATOR.stop();
    }

    @BeforeEach
    void setUp() {
        SIMULATOR.reset();
        when(serviceTokenProvider.token(CATALOG_AUDIENCE, List.of(CATALOG_SCOPE), null,
                TestOrganizations.ORGANIZATION_ID)).thenReturn(SERVICE_TOKEN);

        cohortId = UUID.randomUUID();
        forumId = UUID.randomUUID();
        jdbc.update("INSERT INTO cohort_communities (cohort_id, course_base_id, name, organization_id) VALUES (?, ?, ?, ?)",
                cohortId, UUID.randomUUID(), "Simulated Catalog Community", TestOrganizations.ORGANIZATION_ID);
        jdbc.update("INSERT INTO forums (id, cohort_id, title, created_by_user_id) VALUES (?, ?, ?, ?)",
                forumId, cohortId, "Resolution forum with simulated catalog", UUID.randomUUID());

        when(membership.findRole(cohortId, userId)).thenReturn(Optional.of("STUDENT"));
        when(membership.findRole(cohortId, teacherId)).thenReturn(Optional.of("PROFESSOR"));
    }

    @Test
    @DisplayName("Promedio 1: Alumno con CHALLENGE_COMPLETED publica resolución contra catálogo simulado")
    void allowsStudentWithChallengeCompletedToPublish() throws Exception {
        SIMULATOR.stubPublished(challengeId);

        jdbc.update("INSERT INTO challenge_closures (user_id, challenge_id, cohort_id, source_event_type, closed_at, organization_id) "
                        + "VALUES (?, ?, ?, 'CHALLENGE_COMPLETED', now(), ?)",
                userId, challengeId, cohortId, TestOrganizations.ORGANIZATION_ID);

        publishAs(userId, "STUDENT", resolutionRequest())
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isNotEmpty())
                .andExpect(jsonPath("$.post_type").value("CHALLENGE_RESOLUTION"))
                .andExpect(jsonPath("$.challenge_id").value(challengeId.toString()))
                .andExpect(jsonPath("$.author_user_id").value(userId.toString()));

        assertThat(count("posts")).isEqualTo(1);
        assertThat(SIMULATOR.getRequestCount(challengeId)).isEqualTo(1);

        final ChallengeCatalogSimulator.RecordedRequest recorded = SIMULATOR.getRecordedRequests().get(0);
        assertThat(recorded.authorization()).isEqualTo("Bearer " + SERVICE_TOKEN);
        assertThat(recorded.path()).isEqualTo("/api/engine-challenge/challenges/" + challengeId);
    }

    @ParameterizedTest
    @ValueSource(strings = {"PROFESSOR", "PROFESSOR_READ_ONLY", "GESTOR"})
    @DisplayName("Promedio 4: Docente, gestor y staff publican incondicionalmente sin registro de cierre")
    void allowsStaffToPublishUnconditionally(final String role) throws Exception {
        final UUID staffId = UUID.randomUUID();
        when(membership.findRole(cohortId, staffId)).thenReturn(Optional.of(role));
        SIMULATOR.stubPublished(challengeId);

        publishAs(staffId, role, resolutionRequest())
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.post_type").value("CHALLENGE_RESOLUTION"))
                .andExpect(jsonPath("$.challenge_id").value(challengeId.toString()))
                .andExpect(jsonPath("$.author_user_id").value(staffId.toString()));

        assertThat(count("posts")).isEqualTo(1);
    }

    @Test
    @DisplayName("Promedio 5: Llamadas sucesivas al mismo desafío usan caché Caffeine (1 sola llamada HTTP)")
    void usesCaffeineCacheForSubsequentCalls() throws Exception {
        SIMULATOR.stubPublished(challengeId);

        jdbc.update("INSERT INTO challenge_closures (user_id, challenge_id, cohort_id, source_event_type, closed_at, organization_id) "
                        + "VALUES (?, ?, ?, 'CHALLENGE_COMPLETED', now(), ?)",
                userId, challengeId, cohortId, TestOrganizations.ORGANIZATION_ID);

        publishAs(userId, "STUDENT", resolutionRequest())
                .andExpect(status().isCreated());

        final UUID secondUserId = UUID.randomUUID();
        when(membership.findRole(cohortId, secondUserId)).thenReturn(Optional.of("STUDENT"));
        jdbc.update("INSERT INTO challenge_closures (user_id, challenge_id, cohort_id, source_event_type, closed_at, organization_id) "
                        + "VALUES (?, ?, ?, 'CHALLENGE_COMPLETED', now(), ?)",
                secondUserId, challengeId, cohortId, TestOrganizations.ORGANIZATION_ID);

        final Map<String, Object> secondBody = resolutionRequest();
        secondBody.put("title", "Second resolution to challenge " + challengeId);
        publishAs(secondUserId, "STUDENT", secondBody)
                .andExpect(status().isCreated());

        assertThat(count("posts")).isEqualTo(2);
        assertThat(SIMULATOR.getRequestCount(challengeId)).isEqualTo(1);
    }

    @Test
    @DisplayName("Borde 1: Cierre registrado para otro desafío no autoriza el desafío actual")
    void rejectsStudentWithClosureForDifferentChallenge() throws Exception {
        final UUID otherChallengeId = UUID.randomUUID();
        SIMULATOR.stubPublished(challengeId);

        jdbc.update("INSERT INTO challenge_closures (user_id, challenge_id, cohort_id, source_event_type, closed_at, organization_id) "
                        + "VALUES (?, ?, ?, 'CHALLENGE_COMPLETED', now(), ?)",
                userId, otherChallengeId, cohortId, TestOrganizations.ORGANIZATION_ID);

        publishAs(userId, "STUDENT", resolutionRequest())
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/resolution-not-allowed-yet"));

        assertThat(count("posts")).isEqualTo(0);
    }

    @Test
    @DisplayName("Borde 2: Cierre registrado en otra cohorte no autoriza la cohorte actual")
    void rejectsStudentWithClosureInDifferentCohort() throws Exception {
        final UUID otherCohortId = UUID.randomUUID();
        SIMULATOR.stubPublished(challengeId);

        jdbc.update("INSERT INTO challenge_closures (user_id, challenge_id, cohort_id, source_event_type, closed_at, organization_id) "
                        + "VALUES (?, ?, ?, 'CHALLENGE_COMPLETED', now(), ?)",
                userId, challengeId, otherCohortId, TestOrganizations.ORGANIZATION_ID);

        publishAs(userId, "STUDENT", resolutionRequest())
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/resolution-not-allowed-yet"));

        assertThat(count("posts")).isEqualTo(0);
    }

    @Test
    @DisplayName("Borde 3: Compatibilidad hacia adelante con campos JSON desconocidos devueltos por el catálogo")
    void handlesUnknownExtraFieldsFromCatalog() throws Exception {
        final String extraFieldsJson = String.format("""
                {
                  "id": "%s",
                  "status": "PUBLISHED",
                  "current_version": 3,
                  "type": "PRACTICAL",
                  "difficulty": "INTERMEDIATE",
                  "author_id": "%s",
                  "tags": ["java", "algorithms"],
                  "due_date": null
                }
                """, challengeId, UUID.randomUUID());
        SIMULATOR.stubChallenge(challengeId, 200, extraFieldsJson);

        jdbc.update("INSERT INTO challenge_closures (user_id, challenge_id, cohort_id, source_event_type, closed_at, organization_id) "
                        + "VALUES (?, ?, ?, 'CHALLENGE_COMPLETED', now(), ?)",
                userId, challengeId, cohortId, TestOrganizations.ORGANIZATION_ID);

        publishAs(userId, "STUDENT", resolutionRequest())
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.post_type").value("CHALLENGE_RESOLUTION"));

        assertThat(count("posts")).isEqualTo(1);
    }

    @Test
    @DisplayName("Error 1: Catálogo simulado responde 404 -> responde 422 challenge-not-found y no cachea")
    void rejectsNonexistentChallengeWith422AndNoNegativeCache() throws Exception {
        SIMULATOR.stubNotFound(challengeId);

        publishAs(userId, "STUDENT", resolutionRequest())
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/challenge-not-found"));

        assertThat(count("posts")).isEqualTo(0);
        assertThat(SIMULATOR.getRequestCount(challengeId)).isEqualTo(1);

        publishAs(userId, "STUDENT", resolutionRequest())
                .andExpect(status().isUnprocessableContent());

        assertThat(SIMULATOR.getRequestCount(challengeId)).isEqualTo(2);
    }

    @ParameterizedTest
    @ValueSource(strings = {"DRAFT", "ARCHIVED"})
    @DisplayName("Error 2: Catálogo simulado en estado no PUBLISHED -> responde 422 challenge-not-published")
    void rejectsNonPublishedChallenge(final String statusString) throws Exception {
        SIMULATOR.stubStatus(challengeId, statusString);

        publishAs(teacherId, "PROFESSOR", resolutionRequest())
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/challenge-not-published"));

        assertThat(count("posts")).isEqualTo(0);
    }

    @Test
    @DisplayName("Error 3: Catálogo simulado responde 500 -> responde 503 con cabecera Retry-After: 30")
    void propagates503WhenCatalogFailsWith500() throws Exception {
        SIMULATOR.stubServerError(challengeId);

        publishAs(userId, "STUDENT", resolutionRequest())
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().string(HttpHeaders.RETRY_AFTER, "30"))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/service-unavailable"));

        assertThat(count("posts")).isEqualTo(0);
    }

    @Test
    @DisplayName("Error 4: Alumno sin cierre de intento en catálogo simulado recibe 403")
    void rejectsStudentWithoutClosure() throws Exception {
        SIMULATOR.stubPublished(challengeId);

        publishAs(userId, "STUDENT", resolutionRequest())
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/resolution-not-allowed-yet"));

        assertThat(count("posts")).isEqualTo(0);
    }

    @Test
    @DisplayName("Error 5: Petición sin challenge_id es rechazada con 422 validation-failed sin invocar catálogo")
    void rejectsMissingChallengeIdWithoutCallingCatalog() throws Exception {
        final Map<String, Object> body = resolutionRequest();
        body.remove("challenge_id");

        publishAs(userId, "STUDENT", body)
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-failed"));

        assertThat(count("posts")).isEqualTo(0);
        assertThat(SIMULATOR.getTotalRequestCount()).isEqualTo(0);
    }

    private Map<String, Object> resolutionRequest() {
        final Map<String, Object> body = new HashMap<>();
        body.put("title", "Resolution to Challenge " + challengeId);
        body.put("content_markdown", "Detailed explanation of my challenge resolution.");
        body.put("tags", List.of("java", "solution"));
        body.put("post_type", "CHALLENGE_RESOLUTION");
        body.put("challenge_id", challengeId);
        return body;
    }

    private int count(final String table) {
        final Integer rows = jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
        return rows == null ? 0 : rows;
    }

    private ResultActions publishAs(final UUID callerId, final String role, final Map<String, Object> body)
            throws Exception {
        final String path = "/api/community/forums/" + forumId + "/posts";
        return mvc.perform(post(path)
                .with(IdentityRequests.asUser(callerId, role))
                .contentType(MediaType.APPLICATION_JSON)
                .content(JSON.writeValueAsString(body)));
    }
}
