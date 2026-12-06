package ar.edu.utn.frc.tup.p4.assessment.session.web;

import ar.edu.utn.frc.tup.p4.assessment.session.application.PairingCodeService;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.ConsentCatalog;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.support.AttemptFixture;
import ar.edu.utn.frc.tup.p4.support.MutableClock;
import ar.edu.utn.frc.tup.p4.support.SessionTestClient;
import ar.edu.utn.frc.tup.p4.support.SessionTestClient.Paired;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The desktop readiness signal through the real HTTP stack, with
 * {@code app.assessment.activation.require-desktop-ready} on: a paired and connected app that is
 * still preparing is not seen connected by the Motor and cannot take the activation; once it says
 * it is ready, the Motor sees it connected and the activation is accepted.
 */
@SpringBootTest(properties = {
        "app.assessment.mock.enabled=true",
        "app.assessment.pairing-pepper-ref=inline:test-pepper",
        "app.assessment.max-codes-per-attempt=50",
        "app.assessment.session.rate-limit.max-requests=1000",
        "app.assessment.activation.require-desktop-ready=true",
        "spring.datasource.url=jdbc:h2:mem:desktop-ready-it;DB_CLOSE_DELAY=-1"})
@ActiveProfiles("dev")
@AutoConfigureMockMvc
class DesktopReadyActivationIntegrationTest {

    private static final Instant START = Instant.now().truncatedTo(ChronoUnit.SECONDS);
    private static final String SESSIONS = "/api/practical-challenge/assessment/sessions/";
    private static final String ATTEMPTS = "/api/practical-challenge/attempts/";
    private static final String ORGANIZATION = "7e570000-0000-4000-8000-000000000001";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private PairingCodeService pairingCodes;

    @Autowired
    private ConsentCatalog catalog;

    @Autowired
    private MutableClock clock;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private ApplicationContext context;

    private SessionTestClient client;

    @TestConfiguration
    static class FixedClockConfig {

        @Bean
        @Primary
        MutableClock testClock() {
            return new MutableClock(START);
        }
    }

    @BeforeEach
    void setUp() {
        clock.set(START);
        client = new SessionTestClient(mockMvc, pairingCodes, catalog, clock::instant);
    }

    private HttpHeaders assessment(Paired paired, String scopes) {
        HttpHeaders headers = new HttpHeaders();
        headers.add(HttpHeaders.AUTHORIZATION, "Bearer " + paired.token());
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "assessment");
        headers.add(IdentityHeaders.ATTEMPT_ID, paired.attemptId());
        headers.add(IdentityHeaders.ASSESSMENT_SCOPES, scopes);
        headers.add(IdentityHeaders.ORGANIZATION_ID, ORGANIZATION);
        headers.add(PublicSessionController.CONTRACT_HEADER, "1.0");
        return headers;
    }

    private HttpHeaders assessment(Paired paired) {
        return assessment(paired, "assessment.ingest,assessment.git,assessment.ai,assessment.submit");
    }

    private HttpHeaders motor() {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "service");
        headers.add(IdentityHeaders.SERVICE_ID, "engine-challenge-service");
        headers.add(IdentityHeaders.SERVICE_SCOPES, "MS,practical-challenge.ping.read");
        headers.add(IdentityHeaders.ORGANIZATION_ID, ORGANIZATION);
        return headers;
    }

    private ResultActions activate(AttemptEntity attempt, String sessionId) throws Exception {
        String body = "{\"attempt_id\":\"" + attempt.getId() + "\",\"student_id\":\"" + attempt.getStudentId()
                + "\",\"course_id\":null,\"started_at\":\"" + clock.instant() + "\",\"deadline\":null,"
                + "\"activation_key\":\"" + UUID.randomUUID() + "\",\"desktop_session_id\":\"" + sessionId + "\"}";
        return mockMvc.perform(post(ATTEMPTS + attempt.getId() + "/activation").headers(motor())
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions provisioningStatus(AttemptEntity attempt) throws Exception {
        return mockMvc.perform(get(ATTEMPTS + attempt.getId() + "/provisioning-status").headers(motor()));
    }

    private Instant readyAt(Paired paired) {
        Timestamp stored = jdbc.queryForObject("select desktop_ready_at from assessment_sessions where session_id = ?",
                Timestamp.class, UUID.fromString(paired.sessionId()));
        return stored == null ? null : stored.toInstant();
    }

    @Test
    void theMotorSeesTheDesktopConnectedAndActivatesOnlyOnceTheAppSaysItIsReady() throws Exception {
        AttemptEntity attempt = new AttemptFixture(context).createAttempt("10000000-0000-4000-8000-0000000000b1");
        jdbc.update("update attempts set activation_required = true where attempt_id = ?", attempt.getId());
        Paired paired = client.pair(attempt);

        // Paired and alive, but still downloading images: the Motor sees no connected desktop.
        mockMvc.perform(post(SESSIONS + paired.sessionId() + "/heartbeat").headers(assessment(paired)))
                .andExpect(status().isNoContent());
        provisioningStatus(attempt).andExpect(status().isOk())
                .andExpect(jsonPath("$.desktop_required").value(true))
                .andExpect(jsonPath("$.desktop_connected").value(false))
                .andExpect(jsonPath("$.desktop_session_id").value(paired.sessionId()))
                .andExpect(jsonPath("$.desktop_last_signal_at").isNotEmpty());
        // The app and the web still read the real connection.
        mockMvc.perform(get(SESSIONS + paired.sessionId() + "/status").headers(assessment(paired)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.connection").value("ONLINE"));
        activate(attempt, paired.sessionId()).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PRACTICAL_DESKTOP_NOT_CONNECTED"))
                .andExpect(jsonPath("$.params.retryable").value(true))
                .andExpect(jsonPath("$.params.desktop_ready").value(false));

        // The app finished preparing: it says so, and repeating it keeps the first moment.
        clock.advance(Duration.ofSeconds(40));
        Instant firstReady = clock.instant();
        mockMvc.perform(post(SESSIONS + paired.sessionId() + "/ready").headers(assessment(paired)))
                .andExpect(status().isNoContent());
        clock.advance(Duration.ofSeconds(5));
        mockMvc.perform(post(SESSIONS + paired.sessionId() + "/ready").headers(assessment(paired)))
                .andExpect(status().isNoContent());
        assertThat(readyAt(paired)).isEqualTo(firstReady);

        provisioningStatus(attempt).andExpect(status().isOk())
                .andExpect(jsonPath("$.desktop_connected").value(true))
                .andExpect(jsonPath("$.activation_state").value("PENDING"));
        activate(attempt, paired.sessionId()).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACTIVATED"))
                .andExpect(jsonPath("$.data_plane_allowed").value(true));
    }

    @Test
    void theReadySignalNeedsTheIngestScopeAndTheSessionOfThePath() throws Exception {
        AttemptEntity attempt = new AttemptFixture(context).createAttempt("10000000-0000-4000-8000-0000000000b2");
        jdbc.update("update attempts set activation_required = true where attempt_id = ?", attempt.getId());
        Paired paired = client.pair(attempt);

        mockMvc.perform(post(SESSIONS + paired.sessionId() + "/ready")
                        .headers(assessment(paired, "assessment.git,assessment.ai")))
                .andExpect(status().isForbidden());
        mockMvc.perform(post(SESSIONS + UUID.randomUUID() + "/ready").headers(assessment(paired)))
                .andExpect(status().isForbidden());
        assertThat(readyAt(paired)).isNull();
    }
}
