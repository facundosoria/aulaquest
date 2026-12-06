package ar.edu.utn.frc.tup.p4.assessment.session.web;

import ar.edu.utn.frc.tup.p4.assessment.session.application.PairingCodeService;
import ar.edu.utn.frc.tup.p4.assessment.session.application.SessionSweeper;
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

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "app.assessment.mock.enabled=true",
        "app.assessment.pairing-pepper-ref=inline:test-pepper",
        "app.assessment.max-codes-per-attempt=50",
        "app.assessment.session.rate-limit.max-requests=1000",
        "spring.datasource.url=jdbc:h2:mem:heartbeat-it;DB_CLOSE_DELAY=-1"})
@ActiveProfiles("dev")
@AutoConfigureMockMvc
class SessionLifecycleStatusIntegrationTest {

    private static final Instant START = Instant.now().truncatedTo(ChronoUnit.SECONDS);
    private static final String BASE = "/api/practical-challenge/assessment/sessions/";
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
    private SessionSweeper sweeper;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.TelemetryReadRepository telemetry;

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

    private HttpHeaders assessment(Paired paired) {
        HttpHeaders headers = new HttpHeaders();
        headers.add(HttpHeaders.AUTHORIZATION, "Bearer " + paired.token());
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "assessment");
        headers.add(IdentityHeaders.ATTEMPT_ID, paired.attemptId());
        headers.add(IdentityHeaders.ASSESSMENT_SCOPES, "assessment.ingest,assessment.git,assessment.ai,assessment.submit");
        headers.add(IdentityHeaders.ORGANIZATION_ID, ORGANIZATION);
        headers.add(PublicSessionController.CONTRACT_HEADER, "1.0");
        return headers;
    }

    @Test
    void theHeartbeatKeepsTheSessionConnectedAndTheLifecycleRouteReportsThePendingActivation() throws Exception {
        AttemptEntity attempt = new AttemptFixture(context).createAttempt("10000000-0000-4000-8000-000000000001");
        jdbc.update("update attempts set activation_required = true where attempt_id = ?", attempt.getId());
        Paired paired = client.pair(attempt);

        clock.advance(java.time.Duration.ofSeconds(30));
        mockMvc.perform(post(BASE + paired.sessionId() + "/heartbeat").headers(assessment(paired)))
                .andExpect(status().isNoContent());

        mockMvc.perform(get(BASE + paired.sessionId() + "/status").headers(assessment(paired)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.activation_supported").value(true))
                .andExpect(jsonPath("$.activation_required").value(true))
                .andExpect(jsonPath("$.activation_state").value("PENDING"))
                .andExpect(jsonPath("$.deadline").doesNotExist())
                .andExpect(jsonPath("$.accepts_late_delivery").value(false))
                .andExpect(jsonPath("$.connection").value("ONLINE"))
                .andExpect(jsonPath("$.workspace_status").value("READY"));
    }

    @Test
    void theLifecycleRouteRejectsAForeignAttemptAndAnExpiredCredential() throws Exception {
        AttemptEntity first = new AttemptFixture(context).createAttempt("10000000-0000-4000-8000-000000000001");
        Paired paired = client.pair(first);
        AttemptEntity second = new AttemptFixture(context).createAttempt("10000000-0000-4000-8000-000000000002");

        HttpHeaders foreign = assessment(paired);
        foreign.set(IdentityHeaders.ATTEMPT_ID, second.getId());
        mockMvc.perform(get(BASE + paired.sessionId() + "/status").headers(foreign))
                .andExpect(status().isForbidden());

        clock.advance(java.time.Duration.ofMinutes(31));
        mockMvc.perform(get(BASE + paired.sessionId() + "/status").headers(assessment(paired)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void theLifecycleRouteStaysReadableAfterATechnicalAbort() throws Exception {
        AttemptEntity attempt = new AttemptFixture(context).createAttempt("10000000-0000-4000-8000-000000000001");
        jdbc.update("update attempts set activation_required = true where attempt_id = ?", attempt.getId());
        Paired paired = client.pair(attempt);

        String abortBody = "{\"attempt_id\":\"" + attempt.getId() + "\",\"abort_key\":\""
                + UUID.randomUUID() + "\",\"reason\":\"PROVIDER_TERMINAL_FAILURE\",\"detail\":null}";
        HttpHeaders service = new HttpHeaders();
        service.add(IdentityHeaders.PRINCIPAL_TYPE, "service");
        service.add(IdentityHeaders.SERVICE_ID, "engine-challenge-service");
        service.add(IdentityHeaders.SERVICE_SCOPES, "MS,practical-challenge.ping.read");
        service.add(IdentityHeaders.ORGANIZATION_ID, ORGANIZATION);
        mockMvc.perform(post("/api/practical-challenge/attempts/" + attempt.getId() + "/abort").headers(service)
                        .contentType(MediaType.APPLICATION_JSON).content(abortBody))
                .andExpect(status().isOk());

        mockMvc.perform(get(BASE + paired.sessionId() + "/status").headers(assessment(paired)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.session_state").value("REVOKED"))
                .andExpect(jsonPath("$.activation_state").value("ABORTED"))
                .andExpect(jsonPath("$.technical_abort_reason").value("PROVIDER_TERMINAL_FAILURE"))
                .andExpect(jsonPath("$.cleanup_state").exists());
    }

    @Test
    void theLifecycleRouteSaysWhenTheAttemptAcceptsALateDelivery() throws Exception {
        AttemptEntity attempt = new AttemptFixture(context).createAttempt("10000000-0000-4000-8000-000000000001");
        jdbc.update("update attempts set deadline = ?, late_close_at = ? where attempt_id = ?",
                java.sql.Timestamp.from(START.plus(java.time.Duration.ofHours(1))),
                java.sql.Timestamp.from(START.plus(java.time.Duration.ofHours(49))), attempt.getId());
        Paired paired = client.pair(attempt);

        mockMvc.perform(get(BASE + paired.sessionId() + "/status").headers(assessment(paired)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accepts_late_delivery").value(true))
                .andExpect(jsonPath("$.deadline").value(START.plus(java.time.Duration.ofHours(1)).toString()));
    }

    @Test
    void theTelemetryPeriodOfALateAttemptEndsAtItsLateClose() {
        AttemptEntity attempt = new AttemptFixture(context).createAttempt("10000000-0000-4000-8000-000000000001");
        Instant lateClose = START.plus(java.time.Duration.ofHours(49));
        jdbc.update("update attempts set deadline = ?, late_close_at = ? where attempt_id = ?",
                java.sql.Timestamp.from(START.plus(java.time.Duration.ofHours(1))), java.sql.Timestamp.from(lateClose),
                attempt.getId());

        org.assertj.core.api.Assertions.assertThat(telemetry.period(attempt.getId()).deadline()).isEqualTo(lateClose);
    }
}
