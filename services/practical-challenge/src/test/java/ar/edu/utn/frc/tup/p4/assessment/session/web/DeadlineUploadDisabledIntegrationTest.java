package ar.edu.utn.frc.tup.p4.assessment.session.web;

import ar.edu.utn.frc.tup.p4.assessment.session.application.PairingCodeService;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.ConsentCatalog;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.DeadlineUploadClaimJpaRepository;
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

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The deadline upload with its feature switch off, which is the default deployment (SES-019): the opt-in is
 * still recorded, but no window is advertised, no claim is reserved and nothing about it is granted. Turning
 * the switch on is a deployment decision, never a client one.
 */
@SpringBootTest(properties = {
        "app.assessment.enabled=true",
        "app.assessment.mock.enabled=true",
        "app.assessment.pairing-pepper-ref=inline:test-pepper",
        "app.assessment.max-codes-per-attempt=50",
        "app.assessment.session.rate-limit.max-requests=1000",
        "spring.datasource.url=jdbc:h2:mem:deadline-upload-off-it;DB_CLOSE_DELAY=-1"})
@ActiveProfiles("dev")
@AutoConfigureMockMvc
@SuppressWarnings("PMD.CommentSize")
class DeadlineUploadDisabledIntegrationTest {

    private static final Instant START = Instant.now().truncatedTo(ChronoUnit.SECONDS);

    private static final Instant DEADLINE = START.plusSeconds(60);

    private static final String SHA = "a".repeat(40);

    private static final String ERROR = "https://tpi.utn.frc/errors/";

    private static final String PRIVATE_ATTEMPTS = "/api/practical-challenge/assessment/attempts/";

    private static final String PRIVATE_SESSIONS = "/api/practical-challenge/assessment/sessions/";

    private static final String SCOPES = "assessment.ingest,assessment.git,assessment.ai,assessment.submit";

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
    private DeadlineUploadClaimJpaRepository claims;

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

    private AttemptEntity attempt() {
        AttemptEntity attempt = new AttemptFixture(context).createAttempt("student-" + UUID.randomUUID());
        jdbc.update("UPDATE attempts SET deadline = ?, on_time_limit = 'SUBMIT', attempt_mode = 'PRACTICE' "
                + "WHERE attempt_id = ?", Timestamp.from(DEADLINE), attempt.getId());
        return attempt;
    }

    private HttpHeaders assessment(Paired paired) {
        HttpHeaders headers = new HttpHeaders();
        headers.add(HttpHeaders.AUTHORIZATION, "Bearer " + paired.token());
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "assessment");
        headers.add(IdentityHeaders.ATTEMPT_ID, paired.attemptId());
        headers.add(IdentityHeaders.ASSESSMENT_SCOPES, SCOPES);
        headers.add(IdentityHeaders.ORGANIZATION_ID, ORGANIZATION);
        headers.add(PublicSessionController.CONTRACT_HEADER, "1.0");
        return headers;
    }

    @Test
    void theOptInIsRecordedButTheWindowIsNeverAdvertised() throws Exception {
        AttemptEntity attempt = attempt();
        Paired session = client.pairWithDeadlineUpload(attempt);

        assertThat(jdbc.queryForObject("SELECT supports_deadline_upload FROM assessment_sessions "
                + "WHERE session_id = ?", Boolean.class, UUID.fromString(session.sessionId()))).isTrue();

        mockMvc.perform(get(PRIVATE_SESSIONS + session.sessionId() + "/status").headers(assessment(session)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.deadline_upload_until").doesNotExist())
                .andExpect(jsonPath("$.submission").doesNotExist());
    }

    @Test
    void noClaimIsReservedWhileTheSwitchIsOff() throws Exception {
        AttemptEntity attempt = attempt();
        Paired session = client.pairWithDeadlineUpload(attempt);
        clock.set(DEADLINE.plusSeconds(5));

        mockMvc.perform(post(PRIVATE_ATTEMPTS + attempt.getId() + "/deadline-upload")
                        .headers(assessment(session))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(client.deadlineUploadBody(session, attempt.getId(), SHA, clock.instant())))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value(ERROR + "deadline-upload-refused"))
                .andExpect(jsonPath("$.params.reason").value("NOT_ELIGIBLE"));

        assertThat(claims.existsById(attempt.getId())).isFalse();
    }
}
