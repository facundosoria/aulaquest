package ar.edu.utn.frc.tup.p4.assessment.session.web;

import ar.edu.utn.frc.tup.p4.assessment.session.application.PairingCodeService;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.ConsentCatalog;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.mock.InMemorySessionEventSink;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.mock.InMemorySessionEventSink.RecordedEvent;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.mock.MockAttemptDeadlineAdapter;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.support.AttemptFixture;
import ar.edu.utn.frc.tup.p4.support.DeviceKeyFixture;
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
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Revocation by an administrator (SES-007) and logout (SES-010), and that a closed
 * session fails on the very next request on every scope (T-011).
 */
@SpringBootTest(properties = {
        "app.assessment.mock.enabled=true",
        "app.assessment.pairing-pepper-ref=inline:test-pepper",
        "app.assessment.max-codes-per-attempt=50",
        "app.assessment.session.rate-limit.max-requests=1000",
        "spring.datasource.url=jdbc:h2:mem:revoke-it;DB_CLOSE_DELAY=-1"})
@ActiveProfiles("dev")
@AutoConfigureMockMvc
class SessionRevokeLogoutIntegrationTest {

    private static final Instant START = Instant.now().truncatedTo(ChronoUnit.SECONDS);

    private static final String PUBLIC = "/api/practical-challenge/public/assessment/sessions/";

    private static final String PRIVATE = "/api/practical-challenge/assessment/sessions/";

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
    private AttemptJpaRepository attemptRepository;

    @Autowired
    private MockAttemptDeadlineAdapter deadlines;

    @Autowired
    private ApplicationContext context;

    private SessionTestClient client;

    private AttemptEntity attempt;

    private Paired session;

    private DeviceKeyFixture device;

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
        device = new DeviceKeyFixture();
        session = client.pair(attempt, UUID.randomUUID().toString(), device);
    }

    private static HttpHeaders user(String userId, String roles) {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "user");
        headers.add(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001");
        headers.add(IdentityHeaders.USER_ID, userId);
        headers.add(IdentityHeaders.USER_ROLES, roles);
        return headers;
    }

    private ResultActions revoke(String sessionId, HttpHeaders headers, String body) throws Exception {
        return mockMvc.perform(post(PRIVATE + sessionId + "/revoke").headers(headers)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions logout(Paired target, String signedAt, String signature) throws Exception {
        return mockMvc.perform(post(PUBLIC + target.sessionId() + "/logout")
                .header("X-Assessment-Contract", "1.0").contentType(MediaType.APPLICATION_JSON)
                .content("{\"signed_at\":\"" + signedAt + "\",\"signature\":\"" + signature + "\"}"));
    }

    private ResultActions logout(Paired target) throws Exception {
        String signedAt = clock.instant().toString();
        return logout(target, signedAt, client.logoutSignature(target, clock.instant()));
    }

    private Map<String, Object> row(Paired target) {
        return jdbc.queryForMap("select * from assessment_sessions where session_id = ?",
                UUID.fromString(target.sessionId()));
    }

    private List<RecordedEvent> revocations(Paired target) {
        return events.eventsOf(UUID.fromString(target.sessionId())).stream()
                .filter(event -> "SESSION_REVOKED".equals(event.type())).toList();
    }

    private void assertRevokedOnEveryScope(Paired target, String reason) throws Exception {
        for (String scope : SCOPES) {
            client.ping(target.sessionId(), target.token(), scope).andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.type").value(ERROR + "session-revoked"))
                    .andExpect(jsonPath("$.revocation_reason").value(reason));
        }
        mockMvc.perform(post(PUBLIC + target.sessionId() + "/token/refresh").header("X-Assessment-Contract", "1.0")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"signed_at\":\"" + clock.instant() + "\",\"signature\":\"AAAA\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void onlyTheRevokingRolesMayRevoke() throws Exception {
        String body = "{\"reason\":\"Reported lost laptop\"}";

        revoke(session.sessionId(), user("student-1", "STUDENT"), body).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value(ERROR + "access-denied"));
        revoke(session.sessionId(), user("prof-1", "PROFESSOR"), body).andExpect(status().isForbidden());
        revoke(session.sessionId(), user("both-1", "STUDENT,PROFESSOR"), body).andExpect(status().isForbidden());
        HttpHeaders service = new HttpHeaders();
        service.add(IdentityHeaders.PRINCIPAL_TYPE, "service");
        service.add(IdentityHeaders.SERVICE_ID, "some-service");
        service.add(IdentityHeaders.SERVICE_SCOPES, "MS");
        service.add(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001");
        revoke(session.sessionId(), service, body).andExpect(status().isForbidden());
        revoke(session.sessionId(), new HttpHeaders(), body).andExpect(status().isUnauthorized());
        assertThat(row(session)).containsEntry("STATE", "ACTIVE");
        client.ping(session.sessionId(), session.token(), "INGEST").andExpect(status().isOk());

        revoke(session.sessionId(), user("admin-1", "ADMIN"), body).andExpect(status().isNoContent());
        assertThat(row(session)).containsEntry("STATE", "REVOKED");
    }

    @Test
    void aGestorMayRevokeToo() throws Exception {
        revoke(session.sessionId(), user("gestor-1", "GESTOR"), "{\"reason\":\"Suspicious activity\"}")
                .andExpect(status().isNoContent());

        assertThat(row(session)).containsEntry("END_REASON", "ADMIN").containsEntry("ENDED_BY", "gestor-1");
    }

    @Test
    void theReasonIsRequiredAndBetween5And500Characters() throws Exception {
        for (String body : new String[] {"{}", "{\"reason\":\"abcd\"}", "{\"reason\":\"   ab   \"}",
                "{\"reason\":\"" + "x".repeat(501) + "\"}"}) {
            revoke(session.sessionId(), user("admin-1", "ADMIN"), body).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.type").value(ERROR + "validation-error"));
        }

        assertThat(row(session)).containsEntry("STATE", "ACTIVE");
        revoke(session.sessionId(), user("admin-1", "ADMIN"), "{\"reason\":\"" + "x".repeat(500) + "\"}")
                .andExpect(status().isNoContent());
    }

    @Test
    void aRevocationKeepsWhoAndWhyAndStopsEveryOperationAtOnce() throws Exception {
        revoke(session.sessionId(), user("admin-1", "ADMIN"), "{\"reason\":\"  Reported lost laptop  \"}")
                .andExpect(status().isNoContent());

        assertThat(row(session)).containsEntry("STATE", "REVOKED").containsEntry("END_REASON", "ADMIN")
                .containsEntry("ENDED_BY", "admin-1").containsEntry("END_NOTE", "Reported lost laptop");
        assertThat(row(session).get("ACTIVE_ATTEMPT_ID")).isNull();
        assertThat(revocations(session)).hasSize(1);
        assertThat(revocations(session).get(0).payload()).containsEntry("reason", "ADMIN")
                .containsEntry("actorId", "admin-1");
        assertRevokedOnEveryScope(session, "ADMIN");
    }

    @Test
    void aClosedSessionAnswers409AndRecordsNoSecondEvent() throws Exception {
        HttpHeaders admin = user("admin-1", "ADMIN");
        revoke(session.sessionId(), admin, "{\"reason\":\"Reported lost laptop\"}").andExpect(status().isNoContent());

        revoke(session.sessionId(), admin, "{\"reason\":\"Reported lost laptop\"}").andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value(ERROR + "session-not-active"));

        assertThat(revocations(session)).hasSize(1);
    }

    @Test
    void anUnknownSessionIsNotFound() throws Exception {
        revoke(UUID.randomUUID().toString(), user("admin-1", "ADMIN"), "{\"reason\":\"Reported lost laptop\"}")
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.type").value(ERROR + "session-not-found"));
    }

    @Test
    void revokingNeverTouchesTheAttemptOrItsDeadline() throws Exception {
        AttemptEntity before = attemptRepository.findById(attempt.getId()).orElseThrow();
        Instant deadline = deadlines.deadlineOf(before).orElseThrow();

        revoke(session.sessionId(), user("admin-1", "ADMIN"), "{\"reason\":\"Reported lost laptop\"}")
                .andExpect(status().isNoContent());
        logout(client.pair(attempt)).andExpect(status().isNoContent());

        AttemptEntity after = attemptRepository.findById(attempt.getId()).orElseThrow();
        assertThat(deadlines.deadlineOf(after)).contains(deadline);
        assertThat(after.getSubmissionDatetime()).isNull();
        assertThat(before.getSubmissionDatetime()).isNull();
        assertThat(after.getCreationDatetime()).isEqualTo(before.getCreationDatetime());
        assertThat(after.getHeadSha()).isEqualTo(before.getHeadSha());
    }

    @Test
    void aLogoutRevokesTheSessionAndRecordsTheStudentAsActor() throws Exception {
        logout(session).andExpect(status().isNoContent());

        assertThat(row(session)).containsEntry("STATE", "REVOKED").containsEntry("END_REASON", "LOGOUT")
                .containsEntry("ENDED_BY", "student-1");
        assertThat(row(session).get("END_NOTE")).isNull();
        assertThat(revocations(session)).hasSize(1);
        assertThat(revocations(session).get(0).payload()).containsEntry("reason", "LOGOUT")
                .containsEntry("actorId", "student-1");
        assertRevokedOnEveryScope(session, "LOGOUT");
    }

    @Test
    void aSecondLogoutFindsTheSessionRevoked() throws Exception {
        logout(session).andExpect(status().isNoContent());

        logout(session).andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value(ERROR + "session-not-active"));

        assertThat(revocations(session)).hasSize(1);
    }

    @Test
    void aLogoutStillWorksAfterTheAttemptWasSubmitted() throws Exception {
        attempt.recordSubmission("abc123");
        attemptRepository.save(attempt);
        client.ping(session.sessionId(), session.token(), "GIT").andExpect(status().isConflict());

        logout(session).andExpect(status().isNoContent());

        assertThat(row(session)).containsEntry("STATE", "REVOKED");
    }

    @Test
    void aLogoutNeedsTheContractHeaderAndTheDeviceSignatureOfThatSession() throws Exception {
        mockMvc.perform(post(PUBLIC + session.sessionId() + "/logout").contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value(ERROR + "unsupported-contract-version"));
        logout(session, clock.instant().toString(), "AAAA").andExpect(status().isUnauthorized());
        String foreignSessionId = UUID.randomUUID().toString();
        String signedAt = clock.instant().toString();
        String foreignSignature = device.sign("tpi-assessment-logout\n" + foreignSessionId + "\n" + signedAt);
        logout(new Paired(foreignSessionId, session.token(), session.attemptId()), signedAt, foreignSignature)
                .andExpect(status().isNotFound());

        assertThat(row(session)).containsEntry("STATE", "ACTIVE");
    }

    @Test
    void theDemoComputerAThenBThenLogoutAndPairAgainOnB() throws Exception {
        String installB = UUID.randomUUID().toString();
        Paired onB = client.pair(attempt, installB, new DeviceKeyFixture());
        client.ping(session.sessionId(), session.token(), "INGEST").andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.type").value(ERROR + "session-revoked"));
        List<RecordedEvent> bEvents = events.eventsOf(UUID.fromString(onB.sessionId()));
        assertThat(bEvents.get(1).type()).isEqualTo("SESSION_SUPERSEDED");
        assertThat(bEvents.get(1).payload()).containsEntry("deviceChanged", true);

        logout(onB).andExpect(status().isNoContent());
        Paired onBAgain = client.pair(attempt, installB, new DeviceKeyFixture());

        List<RecordedEvent> again = events.eventsOf(UUID.fromString(onBAgain.sessionId()));
        assertThat(again).extracting(RecordedEvent::type).containsExactly("SESSION_CONSENT_RECORDED",
                "SESSION_STARTED");
        assertThat(again.get(1).payload()).containsEntry("deviceChanged", false)
                .containsEntry("previousSessionId", onB.sessionId());
        client.ping(onBAgain.sessionId(), onBAgain.token(), "AI").andExpect(status().isOk());
    }
}
