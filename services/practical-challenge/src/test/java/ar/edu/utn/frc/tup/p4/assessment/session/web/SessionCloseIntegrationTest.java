package ar.edu.utn.frc.tup.p4.assessment.session.web;

import ar.edu.utn.frc.tup.p4.assessment.session.application.PairingCodeService;
import ar.edu.utn.frc.tup.p4.assessment.session.application.SessionMetrics;
import ar.edu.utn.frc.tup.p4.assessment.session.application.SessionSweeper;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionEndReason;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AttemptNotActiveException;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentSessionEntity;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentSessionJpaRepository;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.ConsentCatalog;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.PairingCodeJpaRepository;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.mock.InMemorySessionEventSink;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.mock.InMemorySessionEventSink.RecordedEvent;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.mock.MockAttemptDeadlineAdapter;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.support.AttemptFixture;
import ar.edu.utn.frc.tup.p4.support.DeviceKeyFixture;
import ar.edu.utn.frc.tup.p4.support.MutableClock;
import ar.edu.utn.frc.tup.p4.support.SessionTestClient;
import ar.edu.utn.frc.tup.p4.support.SessionTestClient.Paired;

import io.micrometer.core.instrument.MeterRegistry;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The close of an attempt (SES-011): Git and AI stop at once, pending activity is
 * accepted for 10 minutes, then the session ends and the job records why.
 */
@SpringBootTest(properties = {
        "app.assessment.mock.enabled=true",
        "app.assessment.pairing-pepper-ref=inline:test-pepper",
        "app.assessment.max-codes-per-attempt=50",
        "app.assessment.session.rate-limit.max-requests=1000",
        "spring.datasource.url=jdbc:h2:mem:close-it;DB_CLOSE_DELAY=-1"})
@ActiveProfiles("dev")
@AutoConfigureMockMvc
class SessionCloseIntegrationTest {

    private static final Instant START = Instant.now().truncatedTo(ChronoUnit.SECONDS);

    private static final String ERROR = "https://tpi.utn.frc/errors/";

    private static final String[] SCOPES = {null, "INGEST", "GIT", "AI"};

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
    private InMemorySessionEventSink events;

    @Autowired
    private SessionSweeper sweeper;

    @Autowired
    private MeterRegistry meters;

    @Autowired
    private AssessmentSessionJpaRepository sessionRepository;

    @Autowired
    private PairingCodeJpaRepository codeRepository;

    @Autowired
    private MockAttemptDeadlineAdapter deadlines;

    @Autowired
    private ApplicationContext context;

    private SessionTestClient client;

    private AttemptEntity attempt;

    private Paired session;

    @TestConfiguration
    static class FixedClockConfig {

        @Bean
        @Primary
        MutableClock testClock() {
            return new MutableClock(START);
        }
    }

    @BeforeEach
    void setUp() throws Exception {
        clock.set(START);
        client = new SessionTestClient(mockMvc, pairingCodes, catalog, clock::instant);
        attempt = new AttemptFixture(context).createAttempt("10000000-0000-4000-8000-000000000001");
        session = client.pair(attempt);
    }

    private void submitNow() throws Exception {
        mockMvc.perform(post("/api/practical-challenge/assessment/dev/attempts/" + attempt.getId() + "/close")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user").header(IdentityHeaders.USER_ID, "10000000-0000-4000-8000-000000000001").header(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001")
                        .header(IdentityHeaders.USER_ROLES, "STUDENT"))
                .andExpect(status().isNoContent());
    }

    private Map<String, Object> row() {
        return jdbc.queryForMap("select * from assessment_sessions where session_id = ?",
                UUID.fromString(session.sessionId()));
    }

    private List<RecordedEvent> ended() {
        return events.eventsOf(UUID.fromString(session.sessionId())).stream()
                .filter(event -> "SESSION_ENDED".equals(event.type())).toList();
    }

    private void assertExpiredOnEveryScope() throws Exception {
        for (String scope : SCOPES) {
            client.ping(session.sessionId(), session.token(), scope).andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.type").value(ERROR + "session-expired"));
        }
    }

    @Test
    void afterASubmitGitAndAiStopAtOnceButPendingActivityIsAccepted() throws Exception {
        client.ping(session.sessionId(), session.token(), "AI").andExpect(status().isOk());

        submitNow();

        for (String scope : new String[] {"GIT", "AI"}) {
            client.ping(session.sessionId(), session.token(), scope).andExpect(status().isConflict())
                    .andExpect(jsonPath("$.type").value(ERROR + "attempt-not-active"));
        }
        client.ping(session.sessionId(), session.token(), "INGEST").andExpect(status().isOk());
        client.ping(session.sessionId(), session.token(), null).andExpect(status().isOk());
        client.heartbeat(session.sessionId(), session.token()).andExpect(status().isNoContent());
    }

    @Test
    void whenTheGraceIsOverEverythingIsExpiredAndTheSessionEnds() throws Exception {
        double endedBefore = meters.counter(SessionMetrics.EVENTS, "type", "SESSION_ENDED").count();
        submitNow();
        clock.advance(Duration.ofMinutes(10).minusSeconds(1));
        client.ping(session.sessionId(), session.token(), "INGEST").andExpect(status().isOk());
        sweeper.sweepClosures();
        assertThat(row()).containsEntry("STATE", "ACTIVE");

        clock.advance(Duration.ofSeconds(1));
        assertExpiredOnEveryScope();
        sweeper.sweepClosures();

        assertThat(row()).containsEntry("STATE", "ENDED").containsEntry("END_REASON", "SUBMIT");
        assertThat(row().get("ACTIVE_ATTEMPT_ID")).isNull();
        assertThat(ended()).hasSize(1);
        assertThat(ended().get(0).payload()).containsEntry("reason", "SUBMIT");
        sweeper.sweepClosures();
        assertThat(ended()).hasSize(1);
        assertThat(meters.counter(SessionMetrics.EVENTS, "type", "SESSION_ENDED").count()).isGreaterThan(endedBefore);
    }

    @Test
    void theDeadlineClosesTheAttemptAtTheDeadlineAndTheSessionEndsAsExpired() throws Exception {
        deadlines.override(attempt.getId(), START.plus(Duration.ofMinutes(5)));
        clock.advance(Duration.ofMinutes(5));

        client.ping(session.sessionId(), session.token(), "GIT").andExpect(status().isConflict());
        client.ping(session.sessionId(), session.token(), "INGEST").andExpect(status().isOk());
        clock.advance(Duration.ofMinutes(10));
        sweeper.sweepClosures();

        assertThat(row()).containsEntry("STATE", "ENDED").containsEntry("END_REASON", "EXPIRED");
        assertThat(ended().get(0).payload()).containsEntry("reason", "EXPIRED");
    }

    @Test
    void aTokenThatElapsedWithoutAnyCloseMakesTheSessionExpiredWithoutAnEndedEvent() throws Exception {
        clock.advance(Duration.ofMinutes(30));
        sweeper.sweepClosures();

        assertThat(row()).containsEntry("STATE", "EXPIRED");
        assertThat(row().get("ACTIVE_ATTEMPT_ID")).isNull();
        assertThat(ended()).isEmpty();
    }

    @Test
    void aRevokedSessionGetsNoGraceAndTheJobLeavesItAlone() throws Exception {
        submitNow();
        AssessmentSessionEntity stored = sessionRepository.findById(UUID.fromString(session.sessionId())).orElseThrow();
        stored.revoke(SessionEndReason.ADMIN, "30000000-0000-4000-8000-000000000002", "Reported lost laptop", START);
        sessionRepository.save(stored);

        for (String scope : SCOPES) {
            client.ping(session.sessionId(), session.token(), scope).andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.type").value(ERROR + "session-revoked"));
        }
        clock.advance(Duration.ofMinutes(11));
        sweeper.sweepClosures();

        assertThat(row()).containsEntry("STATE", "REVOKED").containsEntry("END_REASON", "ADMIN");
        assertThat(ended()).isEmpty();
    }

    @Test
    void aClosedAttemptGetsNoNewCodeAndNoNewSession() throws Exception {
        String code = client.issueCode(attempt);
        submitNow();

        assertThatThrownBy(() -> client.issueCode(attempt)).isInstanceOf(AttemptNotActiveException.class);
        client.exchange(code, UUID.randomUUID().toString(), new DeviceKeyFixture())
                .andExpect(status().isConflict()).andExpect(jsonPath("$.type").value(ERROR + "attempt-not-active"));
        assertThat(codeRepository.findAll().stream()
                .filter(row -> attempt.getId().equals(row.getLiveAttemptId())).toList())
                .hasSize(1).allMatch(row -> row.getConsumedAt() == null);
        assertThat(jdbc.queryForObject("select count(*) from assessment_sessions where attempt_id = ?", Long.class,
                attempt.getId())).isEqualTo(1);
    }

    @Test
    void anEndedSessionNeverRevivesWithTheSameAccess() throws Exception {
        submitNow();
        clock.advance(Duration.ofMinutes(10));
        sweeper.sweepClosures();

        assertExpiredOnEveryScope();
        client.heartbeat(session.sessionId(), session.token()).andExpect(status().isUnauthorized());
        assertThat(row()).containsEntry("STATE", "ENDED");
    }

    @Test
    void aRenewalAfterTheGraceIsRefused() throws Exception {
        submitNow();
        clock.advance(Duration.ofMinutes(10));
        String signedAt = clock.instant().toString();

        mockMvc.perform(post("/api/practical-challenge/public/assessment/sessions/" + session.sessionId()
                        + "/token/refresh").header("X-Assessment-Contract", "1.0")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"signed_at\":\"" + signedAt + "\",\"signature\":\""
                                + client.refreshSignature(session, clock.instant()) + "\"}"))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.type").value(ERROR + "session-expired"));
    }
}
