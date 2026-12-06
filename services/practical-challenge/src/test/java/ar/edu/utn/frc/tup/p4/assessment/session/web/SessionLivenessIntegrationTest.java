package ar.edu.utn.frc.tup.p4.assessment.session.web;

import ar.edu.utn.frc.tup.p4.assessment.session.application.PairingCodeService;
import ar.edu.utn.frc.tup.p4.assessment.session.application.SessionLivenessService;
import ar.edu.utn.frc.tup.p4.assessment.session.application.SessionSweeper;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionEndReason;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentSessionEntity;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentSessionJpaRepository;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.ConsentCatalog;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.mock.InMemorySessionEventSink;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.mock.InMemorySessionEventSink.RecordedEvent;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.mock.MockAttemptDeadlineAdapter;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.support.AttemptFixture;
import ar.edu.utn.frc.tup.p4.support.Concurrently;
import ar.edu.utn.frc.tup.p4.support.MutableClock;
import ar.edu.utn.frc.tup.p4.support.SessionTestClient;
import ar.edu.utn.frc.tup.p4.support.SessionTestClient.Paired;
import ar.edu.utn.frc.tup.p4.workspace.application.port.StudentIdentityProvider;
import ar.edu.utn.frc.tup.p4.workspace.domain.StudentIdentity;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The connection state of a session (SES-008): offline after three silent heartbeat
 * intervals (60 s with the default 20 s), online again with the next signal, never a
 * penalty, and the deadline is never touched (SES-009).
 */
@SpringBootTest(properties = {
        "app.assessment.mock.enabled=true",
        "app.assessment.pairing-pepper-ref=inline:test-pepper",
        "app.assessment.max-codes-per-attempt=50",
        "app.assessment.session.rate-limit.max-requests=1000",
        "spring.datasource.url=jdbc:h2:mem:liveness-it;DB_CLOSE_DELAY=-1"})
@ActiveProfiles("dev")
@AutoConfigureMockMvc
class SessionLivenessIntegrationTest {

    private static final Instant START = Instant.now().truncatedTo(ChronoUnit.SECONDS);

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
    private SessionLivenessService liveness;

    @Autowired
    private AssessmentSessionJpaRepository sessionRepository;

    @Autowired
    private AttemptJpaRepository attemptRepository;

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

        @Bean
        StudentIdentityProvider authorIdentityProvider() {
            return studentId -> StudentIdentity.of("12345678", studentId, null, null);
        }
    }

    @BeforeEach
    void setUp() throws Exception {
        clock.set(START);
        client = new SessionTestClient(mockMvc, pairingCodes, catalog, clock::instant);
        attempt = new AttemptFixture(context).createAttempt("student-1");
        session = client.pair(attempt);
    }

    private Map<String, Object> row() {
        return jdbc.queryForMap("select * from assessment_sessions where session_id = ?",
                UUID.fromString(session.sessionId()));
    }

    private List<RecordedEvent> stateChanges() {
        return events.eventsOf(UUID.fromString(session.sessionId())).stream()
                .filter(event -> "SESSION_STATE_CHANGED".equals(event.type())).toList();
    }

    private void goOffline() {
        clock.advance(Duration.ofSeconds(60));
        sweeper.sweepLiveness();
    }

    @Test
    void aSessionStartsOnlineWithItsCreationAsLastSignal() {
        assertThat(row()).containsEntry("LIVENESS", "ONLINE");
        assertThat(row().get("LAST_SIGNAL_AT")).isEqualTo(row().get("CREATED_AT"));
    }

    @Test
    void itGoesOfflineExactlyAtThreeIntervalsWithoutAnyPenalty() throws Exception {
        clock.advance(Duration.ofSeconds(59));
        sweeper.sweepLiveness();
        assertThat(row()).containsEntry("LIVENESS", "ONLINE");
        assertThat(stateChanges()).isEmpty();

        clock.advance(Duration.ofSeconds(1));
        sweeper.sweepLiveness();

        assertThat(row()).containsEntry("LIVENESS", "OFFLINE").containsEntry("STATE", "ACTIVE");
        assertThat(row().get("END_REASON")).isNull();
        assertThat(stateChanges()).hasSize(1);
        assertThat(stateChanges().get(0).payload()).containsEntry("from", "ONLINE").containsEntry("to", "OFFLINE");
        client.ping(session.sessionId(), session.token(), "INGEST").andExpect(status().isOk());
    }

    @Test
    void aSignalBringsItBackOnlineAndRecordsTheChange() throws Exception {
        goOffline();

        client.heartbeat(session.sessionId(), session.token()).andExpect(status().isNoContent());

        assertThat(row()).containsEntry("LIVENESS", "ONLINE");
        assertThat(sessionRepository.findById(UUID.fromString(session.sessionId())).orElseThrow()
                .getLastSignalAt()).isEqualTo(clock.instant());
        assertThat(stateChanges()).extracting(event -> event.payload().get("to")).containsExactly("OFFLINE", "ONLINE");
    }

    @Test
    void aSignalWhileOnlineMovesLastSignalButRecordsNoChange() throws Exception {
        clock.advance(Duration.ofSeconds(30));

        client.heartbeat(session.sessionId(), session.token()).andExpect(status().isNoContent());
        clock.advance(Duration.ofSeconds(45));
        sweeper.sweepLiveness();

        assertThat(row()).containsEntry("LIVENESS", "ONLINE");
        assertThat(stateChanges()).isEmpty();
    }

    @Test
    void aSignalThatArrivedFirstWinsOverAStaleSweep() throws Exception {
        clock.advance(Duration.ofSeconds(60));
        assertThat(liveness.silentSessionIds(clock.instant())).contains(UUID.fromString(session.sessionId()));

        client.heartbeat(session.sessionId(), session.token()).andExpect(status().isNoContent());

        assertThat(liveness.markOfflineIfSilent(UUID.fromString(session.sessionId()), clock.instant())).isFalse();
        assertThat(row()).containsEntry("LIVENESS", "ONLINE");
        assertThat(stateChanges()).isEmpty();
    }

    @Test
    void aSignalAndTheSweeperAtTheSameTimeNeverLeaveItStaleOrUnbalanced() throws Exception {
        clock.advance(Duration.ofSeconds(60));
        AtomicInteger turn = new AtomicInteger();

        Concurrently.run(2, () -> {
            if (turn.getAndIncrement() == 0) {
                sweeper.sweepLiveness();
                return "sweep";
            }
            return client.heartbeat(session.sessionId(), session.token()).andReturn().getResponse().getStatus();
        });

        assertThat(row()).containsEntry("LIVENESS", "ONLINE");
        assertThat(stateChanges().size()).isIn(0, 2);
    }

    @Test
    void aClosedSessionIsLeftAloneByTheSweeper() throws Exception {
        AssessmentSessionEntity stored = sessionRepository.findById(UUID.fromString(session.sessionId())).orElseThrow();
        stored.revoke(SessionEndReason.LOGOUT, "student-1", START);
        sessionRepository.save(stored);

        goOffline();

        assertThat(row()).containsEntry("LIVENESS", "ONLINE").containsEntry("STATE", "REVOKED");
        assertThat(stateChanges()).isEmpty();
    }

    @Test
    void anOutageNeverTouchesTheAttemptNorItsDeadline() throws Exception {
        AttemptEntity before = attemptRepository.findById(attempt.getId()).orElseThrow();
        Instant deadline = deadlines.deadlineOf(before).orElseThrow();

        goOffline();
        clock.advance(Duration.ofMinutes(20));
        sweeper.sweepLiveness();

        AttemptEntity after = attemptRepository.findById(attempt.getId()).orElseThrow();
        assertThat(deadlines.deadlineOf(after)).contains(deadline);
        assertThat(after.getSubmissionDatetime()).isNull();
        assertThat(after.getCreationDatetime()).isEqualTo(before.getCreationDatetime());
        assertThat(row()).containsEntry("STATE", "ACTIVE");
    }
}
