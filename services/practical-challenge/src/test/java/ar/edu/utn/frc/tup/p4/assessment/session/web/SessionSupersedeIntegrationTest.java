package ar.edu.utn.frc.tup.p4.assessment.session.web;

import ar.edu.utn.frc.tup.p4.assessment.session.application.PairingCodeService;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionEndReason;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentSessionEntity;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentSessionJpaRepository;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.ConsentCatalog;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.mock.InMemorySessionEventSink;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.mock.InMemorySessionEventSink.RecordedEvent;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.support.AttemptFixture;
import ar.edu.utn.frc.tup.p4.support.Concurrently;
import ar.edu.utn.frc.tup.p4.support.DeviceKeyFixture;
import ar.edu.utn.frc.tup.p4.support.MutableClock;
import ar.edu.utn.frc.tup.p4.support.SessionTestClient;
import ar.edu.utn.frc.tup.p4.support.SessionTestClient.Paired;
import ar.edu.utn.frc.tup.p4.workspace.application.port.StudentIdentityProvider;
import ar.edu.utn.frc.tup.p4.workspace.domain.StudentIdentity;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * A new pairing replaces the active session of the attempt (SES-003): the old one is
 * revoked and linked, the device change is recorded and never blocked, and two
 * simultaneous pairings never leave two active sessions.
 */
@SpringBootTest(properties = {
        "app.assessment.mock.enabled=true",
        "app.assessment.pairing-pepper-ref=inline:test-pepper",
        "app.assessment.max-codes-per-attempt=50",
        "app.assessment.session.rate-limit.max-requests=1000",
        "spring.datasource.url=jdbc:h2:mem:supersede-it;DB_CLOSE_DELAY=-1"})
@ActiveProfiles("dev")
@AutoConfigureMockMvc
class SessionSupersedeIntegrationTest {

    private static final Instant START = Instant.now().truncatedTo(ChronoUnit.SECONDS);

    private static final String REVOKED = "https://tpi.utn.frc/errors/session-revoked";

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
    private AssessmentSessionJpaRepository sessionRepository;

    @Autowired
    private ApplicationContext context;

    private SessionTestClient client;

    private AttemptEntity attempt;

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
    void setUp() {
        clock.set(START);
        client = new SessionTestClient(mockMvc, pairingCodes, catalog, clock::instant);
        attempt = new AttemptFixture(context).createAttempt("student-1");
    }

    private Map<String, Object> row(Paired session) {
        return jdbc.queryForMap("select * from assessment_sessions where session_id = ?",
                UUID.fromString(session.sessionId()));
    }

    private long activeSessions() {
        return jdbc.queryForObject("select count(*) from assessment_sessions where active_attempt_id = ?",
                Long.class, attempt.getId());
    }

    private List<RecordedEvent> eventsOf(Paired session) {
        return events.eventsOf(UUID.fromString(session.sessionId()));
    }

    private static List<String> types(List<RecordedEvent> recorded) {
        return recorded.stream().map(RecordedEvent::type).toList();
    }

    @Test
    void aSecondPairingReplacesTheActiveSessionAndKeepsTheLinks() throws Exception {
        Paired first = client.pair(attempt);
        Paired second = client.pair(attempt);

        Map<String, Object> old = row(first);
        assertThat(old).containsEntry("STATE", "REVOKED").containsEntry("END_REASON", "SUPERSEDED")
                .containsEntry("SUPERSEDED_BY_SESSION_ID", UUID.fromString(second.sessionId()));
        assertThat(old.get("ACTIVE_ATTEMPT_ID")).isNull();
        assertThat(old.get("ENDED_AT")).isNotNull();
        Map<String, Object> current = row(second);
        assertThat(current).containsEntry("STATE", "ACTIVE").containsEntry("ACTIVE_ATTEMPT_ID", attempt.getId())
                .containsEntry("PREVIOUS_SESSION_ID", UUID.fromString(first.sessionId()));
        assertThat(current.get("SUPERSEDED_BY_SESSION_ID")).isNull();
        assertThat(activeSessions()).isEqualTo(1);
    }

    @Test
    void theOldTokenFailsOnEveryScopeAndTheNewOneWorks() throws Exception {
        Paired first = client.pair(attempt);
        Paired second = client.pair(attempt);

        for (String scope : new String[] {null, "INGEST", "GIT", "AI"}) {
            client.ping(first.sessionId(), first.token(), scope).andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.type").value(REVOKED))
                    .andExpect(jsonPath("$.revocation_reason").value("SUPERSEDED"));
            client.ping(second.sessionId(), second.token(), scope).andExpect(status().isOk());
        }
    }

    @Test
    void theDeviceChangedFollowsTheInstallationNeverTheKey() throws Exception {
        String sameInstall = UUID.randomUUID().toString();
        Paired first = client.pair(attempt, sameInstall, new DeviceKeyFixture());
        Paired second = client.pair(attempt, sameInstall, new DeviceKeyFixture());
        Paired third = client.pair(attempt, UUID.randomUUID().toString(), new DeviceKeyFixture());

        Map<String, Object> sameDevice = superseded(second).payload();
        assertThat(sameDevice).containsEntry("deviceChanged", false);
        assertThat(sameDevice.get("previousDeviceKeyId")).isNotEqualTo(sameDevice.get("newDeviceKeyId"));
        assertThat(sameDevice.get("previousInstallId")).isEqualTo(sameDevice.get("newInstallId"));
        assertThat(superseded(third).payload()).containsEntry("deviceChanged", true);
        assertThat(superseded(third).payload()).containsEntry("previousSessionId", second.sessionId());
        assertThat(first.sessionId()).isNotEqualTo(second.sessionId());
    }

    private RecordedEvent superseded(Paired session) {
        return eventsOf(session).stream().filter(event -> "SESSION_SUPERSEDED".equals(event.type())).findFirst()
                .orElseThrow();
    }

    @Test
    void theEventsGoToTheStreamOfEachSessionInOrderWithoutSecrets() throws Exception {
        Paired first = client.pair(attempt);
        Paired second = client.pair(attempt);

        assertThat(types(eventsOf(first))).containsExactly("SESSION_CONSENT_RECORDED", "SESSION_STARTED",
                "SESSION_REVOKED");
        assertThat(eventsOf(first).get(2).payload()).containsEntry("reason", "SUPERSEDED");
        assertThat(types(eventsOf(second))).containsExactly("SESSION_CONSENT_RECORDED", "SESSION_SUPERSEDED",
                "SESSION_STARTED");
        assertThat(superseded(second).payload()).containsEntry("reason", "NEW_PAIRING")
                .containsEntry("previousSessionId", first.sessionId());
        assertThat(eventsOf(second).toString() + eventsOf(first)).doesNotContain(first.token())
                .doesNotContain(second.token());
    }

    @Test
    void theFirstPairingHasNoPreviousSession() throws Exception {
        Paired first = client.pair(attempt);

        assertThat(row(first).get("PREVIOUS_SESSION_ID")).isNull();
        assertThat(types(eventsOf(first))).containsExactly("SESSION_CONSENT_RECORDED", "SESSION_STARTED");
        assertThat(eventsOf(first).get(1).payload()).doesNotContainKeys("previousSessionId", "deviceChanged");
    }

    @Test
    void aClosedSessionIsNotReplacedButTheNewOneIsLinkedToItAndComparesTheDevice() throws Exception {
        String install = UUID.randomUUID().toString();
        Paired first = client.pair(attempt, install, new DeviceKeyFixture());
        AssessmentSessionEntity session = sessionRepository.findById(UUID.fromString(first.sessionId())).orElseThrow();
        session.revoke(SessionEndReason.LOGOUT, "student-1", START);
        sessionRepository.save(session);

        Paired second = client.pair(attempt, install, new DeviceKeyFixture());

        assertThat(row(first)).containsEntry("END_REASON", "LOGOUT");
        assertThat(row(first).get("SUPERSEDED_BY_SESSION_ID")).isNull();
        assertThat(row(second)).containsEntry("PREVIOUS_SESSION_ID", UUID.fromString(first.sessionId()));
        assertThat(types(eventsOf(second))).containsExactly("SESSION_CONSENT_RECORDED", "SESSION_STARTED");
        assertThat(eventsOf(second).get(1).payload()).containsEntry("deviceChanged", false)
                .containsEntry("previousSessionId", first.sessionId());
        assertThat(types(eventsOf(first))).containsExactly("SESSION_CONSENT_RECORDED", "SESSION_STARTED");
    }

    @Test
    void aSessionWhoseTokenAlreadyExpiredIsStillReplaced() throws Exception {
        Paired first = client.pair(attempt);
        clock.advance(Duration.ofMinutes(31));

        Paired second = client.pair(attempt);

        assertThat(row(first)).containsEntry("STATE", "REVOKED");
        assertThat(row(second)).containsEntry("STATE", "ACTIVE");
        assertThat(activeSessions()).isEqualTo(1);
    }

    @ParameterizedTest
    @ValueSource(ints = {2, 10})
    void simultaneousPairingsOfTheSameCodeLeaveExactlyOneActiveSession(int callers) throws Exception {
        Paired first = client.pair(attempt);
        String code = client.issueCode(attempt);
        String install = UUID.randomUUID().toString();
        DeviceKeyFixture device = new DeviceKeyFixture();

        List<Object> statuses = Concurrently.run(callers,
                () -> client.exchange(code, install, device).andReturn().getResponse().getStatus());

        assertThat(statuses).filteredOn(Integer.valueOf(201)::equals).hasSize(1);
        assertThat(statuses).filteredOn(Integer.valueOf(401)::equals).hasSize(callers - 1);
        assertThat(activeSessions()).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from assessment_sessions where attempt_id = ?", Long.class,
                attempt.getId())).isEqualTo(2);
        assertThat(row(first)).containsEntry("STATE", "REVOKED");
    }
}
