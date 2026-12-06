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
import ar.edu.utn.frc.tup.p4.workspace.application.AttemptBranchHeadResolver;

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
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The deadline upload of a paired desktop (SES-019) against the real session filter, the real device proof,
 * the real claim and the real lifecycle read, on H2 with a fixed clock. It proves the opt-in negotiated at the
 * exchange, the reservation, the window and the receipt, and that every refusal reserves nothing and grants no
 * Git route.
 */
@SpringBootTest(properties = {
        "app.assessment.enabled=true",
        "app.assessment.mock.enabled=true",
        "app.assessment.pairing-pepper-ref=inline:test-pepper",
        "app.assessment.max-codes-per-attempt=100",
        "app.assessment.session.rate-limit.max-requests=1000",
        "app.assessment.deadline-upload.enabled=true",
        "spring.datasource.url=jdbc:h2:mem:deadline-upload-it;DB_CLOSE_DELAY=-1"})
@ActiveProfiles("dev")
@AutoConfigureMockMvc
@SuppressWarnings("PMD.CommentSize")
class DeadlineUploadEndpointIntegrationTest {

    private static final Instant START = Instant.now().truncatedTo(ChronoUnit.SECONDS);

    private static final Instant DEADLINE = START.plusSeconds(60);

    private static final Instant WINDOW_END = DEADLINE.plusSeconds(180);

    private static final String SHA = "a".repeat(40);

    private static final String OTHER_SHA = "b".repeat(40);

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

    @MockitoBean
    private AttemptBranchHeadResolver heads;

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

    private AttemptEntity attempt(String policy, String mode) {
        AttemptEntity attempt = new AttemptFixture(context).createAttempt("student-" + UUID.randomUUID());
        jdbc.update("UPDATE attempts SET deadline = ?, on_time_limit = ?, attempt_mode = ? WHERE attempt_id = ?",
                Timestamp.from(DEADLINE), policy, mode, attempt.getId());
        return attempt;
    }

    private HttpHeaders assessment(Paired paired, String attemptHeader, String scopes) {
        HttpHeaders headers = new HttpHeaders();
        headers.add(HttpHeaders.AUTHORIZATION, "Bearer " + paired.token());
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "assessment");
        headers.add(IdentityHeaders.ATTEMPT_ID, attemptHeader);
        headers.add(IdentityHeaders.ASSESSMENT_SCOPES, scopes);
        headers.add(IdentityHeaders.ORGANIZATION_ID, ORGANIZATION);
        headers.add(PublicSessionController.CONTRACT_HEADER, "1.0");
        return headers;
    }

    private ResultActions claimFrom(Paired session, String pathAttemptId, String sha, Instant signedAt,
            String scopes) throws Exception {
        return mockMvc.perform(post(PRIVATE_ATTEMPTS + pathAttemptId + "/deadline-upload")
                .headers(assessment(session, session.attemptId(), scopes))
                .contentType(MediaType.APPLICATION_JSON)
                .content(client.deadlineUploadBody(session, pathAttemptId, sha, signedAt)));
    }

    private ResultActions claim(Paired session, String sha, Instant signedAt) throws Exception {
        return claimFrom(session, session.attemptId(), sha, signedAt, SCOPES);
    }

    private ResultActions lifecycle(Paired session) throws Exception {
        return mockMvc.perform(get(PRIVATE_SESSIONS + session.sessionId() + "/status")
                .headers(assessment(session, session.attemptId(), SCOPES)));
    }

    private void freeze(String attemptId, String sha, Instant frozenAt, String mode) {
        jdbc.update("UPDATE attempts SET submitted_sha = ?, submission_datetime = ?, freeze_mode = ? "
                        + "WHERE attempt_id = ?",
                sha, Timestamp.from(frozenAt), mode, attemptId);
    }

    @Test
    void anOptedInDesktopReservesItsSealedCommitWithinTheWindow() throws Exception {
        AttemptEntity attempt = attempt("SUBMIT", "PRACTICE");
        Paired session = client.pairWithDeadlineUpload(attempt);
        clock.set(DEADLINE.plusSeconds(5));

        claim(session, SHA, clock.instant()).andExpect(status().isOk())
                .andExpect(jsonPath("$.upload_id").isNotEmpty())
                .andExpect(jsonPath("$.upload_until").value(WINDOW_END.toString()));

        assertThat(claims.findById(attempt.getId())).get()
                .satisfies(claim -> assertThat(claim.getCommitSha()).isEqualTo(SHA))
                .satisfies(claim -> assertThat(claim.getSessionId().toString()).isEqualTo(session.sessionId()));
    }

    @Test
    void anUnreadableProviderReservesNothingAndAnswersRetryable() throws Exception {
        AttemptEntity attempt = attempt("SUBMIT", "PRACTICE");
        Paired session = client.pairWithDeadlineUpload(attempt);
        clock.set(DEADLINE.plusSeconds(5));
        when(heads.resolveHead(attempt.getId())).thenThrow(new IllegalStateException("provider down"));

        claim(session, SHA, clock.instant()).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.type").value(ERROR + "deadline-upload-refused"))
                .andExpect(jsonPath("$.params.reason").value("HEAD_UNAVAILABLE"));
        assertThat(claims.existsById(attempt.getId())).isFalse();
    }

    @Test
    void aReplayAnswersTheSameClaimAndASecondCommitIsRefused() throws Exception {
        AttemptEntity attempt = attempt("SUBMIT", "PRACTICE");
        Paired session = client.pairWithDeadlineUpload(attempt);
        clock.set(DEADLINE.plusSeconds(5));
        String uploadId = claim(session, SHA, clock.instant()).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString()
                .replaceAll(".*\"upload_id\":\"([^\"]+)\".*", "$1");

        clock.set(DEADLINE.plusSeconds(60));
        claim(session, SHA, clock.instant()).andExpect(status().isOk())
                .andExpect(jsonPath("$.upload_id").value(uploadId));

        claim(session, OTHER_SHA, clock.instant()).andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value(ERROR + "deadline-upload-refused"))
                .andExpect(jsonPath("$.params.reason").value("ALREADY_CLAIMED"));
        assertThat(claims.findById(attempt.getId())).get()
                .satisfies(claim -> assertThat(claim.getCommitSha()).isEqualTo(SHA));
    }

    @Test
    void theWindowOpensAtTheDeadlineAndClosesAtItsEnd() throws Exception {
        AttemptEntity attempt = attempt("SUBMIT", "PRACTICE");
        Paired session = client.pairWithDeadlineUpload(attempt);

        claim(session, SHA, clock.instant()).andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value(ERROR + "deadline-upload-refused"))
                .andExpect(jsonPath("$.params.reason").value("OUTSIDE_WINDOW"));

        clock.set(WINDOW_END);
        claim(session, SHA, clock.instant()).andExpect(status().isConflict())
                .andExpect(jsonPath("$.params.reason").value("OUTSIDE_WINDOW"));

        assertThat(claims.existsById(attempt.getId())).isFalse();
    }

    @Test
    void aSubmitProofOrAnotherCommitCannotBeReplayedAsAClaim() throws Exception {
        AttemptEntity attempt = attempt("SUBMIT", "PRACTICE");
        Paired session = client.pairWithDeadlineUpload(attempt);
        clock.set(DEADLINE.plusSeconds(5));
        Instant signedAt = clock.instant();
        String submitSignature = client.submitSignature(session, signedAt);

        mockMvc.perform(post(PRIVATE_ATTEMPTS + attempt.getId() + "/deadline-upload")
                        .headers(assessment(session, session.attemptId(), SCOPES))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"session_id\":\"" + session.sessionId() + "\",\"commit_sha\":\"" + SHA
                                + "\",\"signed_at\":\"" + signedAt + "\",\"signature\":\"" + submitSignature
                                + "\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.type").value(ERROR + "signature-invalid"));

        String otherShaSignature = client.deadlineUploadSignature(session, attempt.getId(), OTHER_SHA, signedAt);
        mockMvc.perform(post(PRIVATE_ATTEMPTS + attempt.getId() + "/deadline-upload")
                        .headers(assessment(session, session.attemptId(), SCOPES))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"session_id\":\"" + session.sessionId() + "\",\"commit_sha\":\"" + SHA
                                + "\",\"signed_at\":\"" + signedAt + "\",\"signature\":\"" + otherShaSignature
                                + "\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.type").value(ERROR + "signature-invalid"));

        assertThat(claims.existsById(attempt.getId())).isFalse();
    }

    @Test
    void aStaleSignatureIsRefused() throws Exception {
        AttemptEntity attempt = attempt("SUBMIT", "PRACTICE");
        Paired session = client.pairWithDeadlineUpload(attempt);
        clock.set(DEADLINE.plusSeconds(5));

        claim(session, SHA, clock.instant().minusSeconds(600))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.type").value(ERROR + "signature-invalid"));
        assertThat(claims.existsById(attempt.getId())).isFalse();
    }

    @Test
    void aReplacedDeviceCannotClaimWithItsStillValidToken() throws Exception {
        AttemptEntity attempt = attempt("SUBMIT", "PRACTICE");
        Paired replaced = client.pairWithDeadlineUpload(attempt);
        Paired current = client.pairWithDeadlineUpload(attempt);
        clock.set(DEADLINE.plusSeconds(5));

        claim(replaced, SHA, clock.instant()).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.type").value(ERROR + "session-revoked"))
                .andExpect(jsonPath("$.revocation_reason").value("SUPERSEDED"));
        claim(current, SHA, clock.instant()).andExpect(status().isOk());
    }

    @Test
    void theSubmitScopeAndTheAttemptOfTheSessionAreRequired() throws Exception {
        AttemptEntity attempt = attempt("SUBMIT", "PRACTICE");
        Paired session = client.pairWithDeadlineUpload(attempt);
        AttemptEntity other = attempt("SUBMIT", "PRACTICE");
        clock.set(DEADLINE.plusSeconds(5));

        claimFrom(session, session.attemptId(), SHA, clock.instant(), "assessment.ingest,assessment.git")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value(ERROR + "access-denied"));

        claimFrom(session, other.getId(), SHA, clock.instant(), SCOPES)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value(ERROR + "access-denied"));

        assertThat(claims.existsById(attempt.getId())).isFalse();
    }

    @Test
    void onlyAPracticeSubmitAttemptWithADeadlineAndNoLateWindowQualifies() throws Exception {
        AttemptEntity exam = attempt("SUBMIT", "ASSESSMENT");
        Paired examSession = client.pairWithDeadlineUpload(exam);
        AttemptEntity close = attempt("CLOSE", "PRACTICE");
        Paired closeSession = client.pairWithDeadlineUpload(close);
        AttemptEntity late = attempt("SUBMIT", "PRACTICE");
        jdbc.update("UPDATE attempts SET late_close_at = ? WHERE attempt_id = ?",
                Timestamp.from(DEADLINE.plusSeconds(86_400)), late.getId());
        Paired lateSession = client.pairWithDeadlineUpload(late);
        clock.set(DEADLINE.plusSeconds(5));

        for (Paired refused : List.of(examSession, closeSession, lateSession)) {
            claim(refused, SHA, clock.instant()).andExpect(status().isConflict())
                    .andExpect(jsonPath("$.type").value(ERROR + "deadline-upload-refused"))
                    .andExpect(jsonPath("$.params.reason").value("NOT_ELIGIBLE"));
        }
        assertThat(claims.existsById(exam.getId())).isFalse();
        assertThat(claims.existsById(close.getId())).isFalse();
        assertThat(claims.existsById(late.getId())).isFalse();
    }

    @Test
    void aClientThatDidNotOptInIsNeverAdvertisedNorReserved() throws Exception {
        AttemptEntity attempt = attempt("SUBMIT", "PRACTICE");
        Paired session = client.pair(attempt);
        clock.set(DEADLINE.plusSeconds(5));

        lifecycle(session).andExpect(status().isOk())
                .andExpect(jsonPath("$.deadline_upload_until").doesNotExist())
                .andExpect(jsonPath("$.submission").doesNotExist());
        claim(session, SHA, clock.instant()).andExpect(status().isConflict())
                .andExpect(jsonPath("$.params.reason").value("NOT_ELIGIBLE"));
        assertThat(claims.existsById(attempt.getId())).isFalse();
    }

    @Test
    void theLifecycleKeepsTheWindowOfAnOptedInInProgressAttemptEvenAfterItPassed() throws Exception {
        AttemptEntity attempt = attempt("SUBMIT", "PRACTICE");
        Paired session = client.pairWithDeadlineUpload(attempt);

        lifecycle(session).andExpect(status().isOk())
                .andExpect(jsonPath("$.deadline_upload_until").value(WINDOW_END.toString()))
                .andExpect(jsonPath("$.submission").doesNotExist());

        clock.set(WINDOW_END.plusSeconds(60));
        lifecycle(session).andExpect(status().isOk())
                .andExpect(jsonPath("$.deadline_upload_until").value(WINDOW_END.toString()))
                .andExpect(jsonPath("$.submission").doesNotExist());
    }

    @Test
    void theLifecycleReportsThePersistedFreezeAsTheSubmissionReceipt() throws Exception {
        AttemptEntity attempt = attempt("SUBMIT", "PRACTICE");
        Paired session = client.pairWithDeadlineUpload(attempt);
        freeze(attempt.getId(), SHA, DEADLINE, "AUTO_DEADLINE");

        lifecycle(session).andExpect(status().isOk())
                .andExpect(jsonPath("$.deadline_upload_until").value(WINDOW_END.toString()))
                .andExpect(jsonPath("$.submission.attempt_id").value(attempt.getId()))
                .andExpect(jsonPath("$.submission.submitted_sha").value(SHA))
                .andExpect(jsonPath("$.submission.mode").value("AUTO_DEADLINE"))
                .andExpect(jsonPath("$.submission.frozen_at").value(DEADLINE.toString()))
                .andExpect(jsonPath("$.submission.already_frozen").value(true))
                .andExpect(jsonPath("$.submission.late").value(false))
                .andExpect(jsonPath("$.submission.dispatch_status").doesNotExist())
                .andExpect(jsonPath("$.submission.alreadyFrozen").doesNotExist());
    }

    @Test
    void aLegacyFreezeWithoutAMarkerIsReadAsAManualLateDelivery() throws Exception {
        AttemptEntity attempt = attempt("SUBMIT", "PRACTICE");
        Paired session = client.pairWithDeadlineUpload(attempt);
        freeze(attempt.getId(), SHA, DEADLINE.plusSeconds(30), null);

        lifecycle(session).andExpect(status().isOk())
                .andExpect(jsonPath("$.submission.mode").value("MANUAL"))
                .andExpect(jsonPath("$.submission.late").value(true));
    }

    @Test
    void aMalformedClaimIsRefusedWithoutReserving() throws Exception {
        AttemptEntity attempt = attempt("SUBMIT", "PRACTICE");
        Paired session = client.pairWithDeadlineUpload(attempt);
        clock.set(DEADLINE.plusSeconds(5));

        mockMvc.perform(post(PRIVATE_ATTEMPTS + attempt.getId() + "/deadline-upload")
                        .headers(assessment(session, session.attemptId(), SCOPES))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(client.deadlineUploadBody(session, attempt.getId(), "HEAD", clock.instant())))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.params.reason").value("NOT_ELIGIBLE"));

        mockMvc.perform(post(PRIVATE_ATTEMPTS + attempt.getId() + "/deadline-upload")
                        .headers(assessment(session, session.attemptId(), SCOPES))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"session_id\":\"" + session.sessionId() + "\",\"signed_at\":\""
                                + clock.instant() + "\",\"signature\":\"c2ln\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("commit_sha"))
                .andExpect(jsonPath("$.errors[0].code").value("VALIDATION_REQUIRED"));

        assertThat(claims.existsById(attempt.getId())).isFalse();
    }
}
