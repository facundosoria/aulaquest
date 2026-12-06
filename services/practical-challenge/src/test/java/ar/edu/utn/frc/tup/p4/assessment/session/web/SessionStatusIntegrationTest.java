package ar.edu.utn.frc.tup.p4.assessment.session.web;

import ar.edu.utn.frc.tup.p4.assessment.session.application.PairingCodeService;
import ar.edu.utn.frc.tup.p4.assessment.session.application.SessionSweeper;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionEndReason;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentSessionEntity;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentSessionJpaRepository;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.ConsentCatalog;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.support.AttemptFixture;
import ar.edu.utn.frc.tup.p4.support.MutableClock;
import ar.edu.utn.frc.tup.p4.workspace.application.port.StudentIdentityProvider;
import ar.edu.utn.frc.tup.p4.workspace.domain.StudentIdentity;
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
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** What a student reads about the session of their attempt (SES-008, SES-011). */
@SpringBootTest(properties = {
        "app.assessment.mock.enabled=true",
        "app.assessment.pairing-pepper-ref=inline:test-pepper",
        "app.assessment.max-codes-per-attempt=50",
        "app.assessment.session.rate-limit.max-requests=1000",
        "spring.datasource.url=jdbc:h2:mem:status-it;DB_CLOSE_DELAY=-1"})
@ActiveProfiles("dev")
@AutoConfigureMockMvc
class SessionStatusIntegrationTest {

    private static final Instant START = Instant.now().truncatedTo(ChronoUnit.SECONDS);

    private static final String API = "/api/practical-challenge/assessment/";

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
        attempt = new AttemptFixture(context).createAttempt("10000000-0000-4000-8000-000000000001");
    }

    private ResultActions statusAs(String userId, String roles, String attemptId) throws Exception {
        return mockMvc.perform(get(API + "attempts/" + attemptId + "/session-status")
                .header(IdentityHeaders.PRINCIPAL_TYPE, "user").header(IdentityHeaders.USER_ID, userId).header(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001")
                .header(IdentityHeaders.USER_ROLES, roles));
    }

    private ResultActions read() throws Exception {
        return statusAs("10000000-0000-4000-8000-000000000001", "STUDENT", attempt.getId()).andExpect(status().isOk());
    }

    private void submitNow() throws Exception {
        mockMvc.perform(post(API + "dev/attempts/" + attempt.getId() + "/close")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user").header(IdentityHeaders.USER_ID, "10000000-0000-4000-8000-000000000001").header(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001")
                        .header(IdentityHeaders.USER_ROLES, "STUDENT"))
                .andExpect(status().isNoContent());
    }

    @Test
    void anAttemptWithoutSessionIsNone() throws Exception {
        read().andExpect(jsonPath("$.session").value("NONE")).andExpect(jsonPath("$.connection").doesNotExist())
                .andExpect(jsonPath("$.deadline").exists()).andExpect(jsonPath("$.closed_at").doesNotExist());
    }

    @Test
    void anActiveSessionIsOnlineWithItsLastSignal() throws Exception {
        client.pair(attempt);

        read().andExpect(jsonPath("$.session").value("ACTIVE")).andExpect(jsonPath("$.connection").value("ONLINE"))
                .andExpect(jsonPath("$.last_signal_at").value(START.toString()))
                .andExpect(jsonPath("$.closed_at").doesNotExist());
    }

    @Test
    void aSilentSessionIsOfflineAndASignalBringsItBack() throws Exception {
        Paired session = client.pair(attempt);
        clock.advance(Duration.ofSeconds(60));
        sweeper.sweepLiveness();

        read().andExpect(jsonPath("$.session").value("ACTIVE")).andExpect(jsonPath("$.connection").value("OFFLINE"));

        client.heartbeat(session.sessionId(), session.token()).andExpect(status().isNoContent());
        read().andExpect(jsonPath("$.connection").value("ONLINE"))
                .andExpect(jsonPath("$.last_signal_at").value(clock.instant().toString()));
    }

    @Test
    void afterTheCloseTheStatusSaysWhenWhyAndUntilWhenPendingActivityIsAccepted() throws Exception {
        client.pair(attempt);
        submitNow();

        read().andExpect(jsonPath("$.closed_at").value(START.toString()))
                .andExpect(jsonPath("$.close_reason").value("SUBMIT"))
                .andExpect(jsonPath("$.accepting_pending_activity_until")
                        .value(START.plus(Duration.ofMinutes(10)).toString()));

        clock.advance(Duration.ofMinutes(10));
        sweeper.sweepClosures();
        read().andExpect(jsonPath("$.session").value("ENDED")).andExpect(jsonPath("$.connection").doesNotExist())
                .andExpect(jsonPath("$.close_reason").value("SUBMIT"))
                .andExpect(jsonPath("$.accepting_pending_activity_until").doesNotExist());
    }

    @Test
    void aRevokedSessionIsReportedAsRevoked() throws Exception {
        Paired session = client.pair(attempt);
        AssessmentSessionEntity stored = sessionRepository.findById(UUID.fromString(session.sessionId()))
                .orElseThrow();
        stored.revoke(SessionEndReason.ADMIN, "30000000-0000-4000-8000-000000000002", "Reported lost laptop", START);
        sessionRepository.save(stored);

        read().andExpect(jsonPath("$.session").value("REVOKED")).andExpect(jsonPath("$.connection").doesNotExist());
    }

    @Test
    void anotherStudentAnUnknownAttemptAndANonStudentAreRefused() throws Exception {
        statusAs("10000000-0000-4000-8000-000000000002", "STUDENT", attempt.getId()).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/access-denied"));
        statusAs("10000000-0000-4000-8000-000000000001", "STUDENT", "no-such-attempt")
                .andExpect(status().isNotFound());
        statusAs("20000000-0000-4000-8000-000000000006", "PROFESSOR", attempt.getId()).andExpect(status().isForbidden());
        mockMvc.perform(get(API + "attempts/" + attempt.getId() + "/session-status"))
                .andExpect(status().isUnauthorized());
    }
}
