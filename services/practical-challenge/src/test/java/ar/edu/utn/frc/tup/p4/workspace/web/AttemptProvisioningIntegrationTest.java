package ar.edu.utn.frc.tup.p4.workspace.web;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.AttemptDeadlinePort;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.services.RepositoryNamingService;
import ar.edu.utn.frc.tup.p4.workspace.domain.AttemptRepositoryName;
import ar.edu.utn.frc.tup.p4.workspace.provisioning.AttemptProvisioningSweeper;
import ar.edu.utn.frc.tup.p4.workspace.support.InMemoryGitProviderAdapter;
import ar.edu.utn.frc.tup.p4.workspace.support.TestGitProviderConfiguration;

import org.junit.jupiter.api.BeforeEach;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end check of the asynchronous attempt provisioning: the default wait of
 * `POST /attempts`, the `Prefer: respond-async` answer, the background job
 * reaching READY with its binding, the
 * provisioning-status and session-status shapes, the idempotent replay, the
 * sweeper recovery and the lease, through the real security chain, the real
 * services, H2 and the in-memory provider.
 */
@SpringBootTest(properties = {
        "app.git.default-provider=local",
        "app.git.github.base-template-repository=https://git.test/org/base-template",
        "app.git.github.base-template-commit-sha=aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
        "app.challenges.provisioning.sweeper-interval=PT1H",
        "app.attempts.provisioning.sweeper-interval=PT1H",
        "app.attempts.provisioning.sync-wait=PT3S",
        "app.assessment.pairing-pepper-ref=inline:test-pepper"
})
@AutoConfigureMockMvc
@Import(TestGitProviderConfiguration.class)
@SuppressWarnings("PMD.CommentSize")
class AttemptProvisioningIntegrationTest {

    private static final String CHALLENGES = "/api/practical-challenge/challenges";
    private static final String ATTEMPTS = "/api/practical-challenge/attempts";
    private static final String SESSION_STATUS = "/api/practical-challenge/assessment/attempts/";
    private static final String COURSE_ID = "course-1";
    private static final String COURSE_COHORT_ID = "0d4680bb-8249-4c33-b468-307b55bd0031";
    private static final String ORGANIZATION_ID = "7e570000-0000-4000-8000-000000000001";
    private static final String STUDENT_ID = "7a1b2c3d-4e5f-4a6b-8c9d-0e1f2a3b4c5d";
    private static final String LEGAJO = "12345678";

    private static final String TEMPLATE_FILES = "["
            + "{\"path\":\"README.md\",\"content\":\"# Challenge\"},"
            + "{\"path\":\"pom.xml\",\"content\":\"<project/>\"},"
            + "{\"path\":\"src/main/java/ar/edu/utn/Main.java\",\"content\":\"package ar.edu.utn; class Main {}\"},"
            + "{\"path\":\"tests/grading.yml\",\"content\":\"profile: java21-junit\\n# fixture only\"},"
            + "{\"path\":\"tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java\",\"content\":\"class HiddenTest {}\"}]";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private RepositoryNamingService namingService;

    @Autowired
    private AttemptProvisioningSweeper sweeper;

    /**
     * The production deadline side (T03) is a placeholder that refuses every read
     * with 503; pairing and the session status only need it to answer "nothing
     * closed", like the other assessment integration tests do.
     */
    @MockitoBean(answers = org.mockito.Answers.CALLS_REAL_METHODS)
    private AttemptDeadlinePort deadlines;

    @BeforeEach
    void stubTheDeadline() {
        when(deadlines.deadlineOf(any())).thenReturn(java.util.Optional.of(Instant.now().plusSeconds(3600)));
    }

    @Autowired
    private InMemoryGitProviderAdapter provider;

    @MockitoBean
    private ar.edu.utn.frc.tup.p4.motor.MotorAuthoringContextPort motorAuthoringContext;

    @BeforeEach
    void stubMotorAuthoringContext() {
        when(motorAuthoringContext.fetch(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any()))
                .thenReturn(java.util.Optional.of(ar.edu.utn.frc.tup.p4.motor.MotorAuthoringContextResponse.builder()
                        .authorId("10000000-0000-4000-8000-000000000020")
                        .type("PRACTICAL")
                        .title("Add two numbers")
                        .difficulty(ar.edu.utn.frc.tup.p4.enums.Difficulty.BASIC)
                        .build()));
    }

    @Test
    void aChallengeWithoutStatementStillOpensItsAttempt() throws Exception {
        String challenge = handedOffChallenge();
        String attempt = UUID.randomUUID().toString();

        mockMvc.perform(post(ATTEMPTS).headers(service("MS,practical-challenge.attempt.write"))
                        .contentType(MediaType.APPLICATION_JSON).content(attemptBody(attempt, challenge)))
                .andExpect(status().isCreated());
    }

    @Test
    void aFactThatChangesDuringProvisioningKeepsItsCodeAndFieldsInTheStoredFailureAndTheAnswer() throws Exception {
        String challenge = certifiedChallenge();
        String attempt = UUID.randomUUID().toString();
        java.util.concurrent.atomic.AtomicBoolean changed = new java.util.concurrent.atomic.AtomicBoolean();
        provider.afterStudentRepositoryCreated(() -> {
            if (changed.compareAndSet(false, true)) {
                jdbcTemplate.update("update practical_challenges set statement = ? where practical_challenge_id = ?",
                        "A statement written after the snapshot", challenge);
            }
        });

        mockMvc.perform(post(ATTEMPTS).headers(service("MS,practical-challenge.attempt.write"))
                        .contentType(MediaType.APPLICATION_JSON).content(attemptBody(attempt, challenge)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("PRACTICAL_ATTEMPT_CONTEXT_CHANGED"))
                .andExpect(jsonPath("$.message", org.hamcrest.Matchers.containsString("statement")))
                .andExpect(jsonPath("$.detail", org.hamcrest.Matchers.containsString("statement")));

        assertThat(column("provisioning_status", attempt)).isEqualTo("FAILED");
        assertThat(column("provisioning_error_code", attempt)).isEqualTo("PRACTICAL_ATTEMPT_CONTEXT_CHANGED");
        assertThat(column("provisioning_error_fields", attempt)).isEqualTo("statement");
    }

    /**
     * Creates the challenge the way Motor does: an id and the course, with no
     * statement, and then certifies the template.
     * @return the challenge id
     */
    private String handedOffChallenge() throws Exception {
        String challenge = UUID.randomUUID().toString();
        mockMvc.perform(post(CHALLENGES).headers(user("10000000-0000-4000-8000-000000000020", "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"challenge_id\":\"" + challenge
                                + "\",\"course_id\":\"" + COURSE_ID + "\","
                                + "\"type\":\"ALGORITHMS_WITH_AUTOMATIC_TESTS\",\"language\":\"JAVA\"}"))
                .andExpect(status().isCreated());
        awaitChallengeReady(challenge);
        org.springframework.http.HttpHeaders headers = user("10000000-0000-4000-8000-000000000020", "PROFESSOR");
        mockMvc.perform(post(CHALLENGES + "/" + challenge + "/template/sync")
                        .headers(headers)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(ar.edu.utn.frc.tup.p4.workspace.support.TemplateSyncRequests.body(
                                mockMvc, CHALLENGES, challenge, headers, TEMPLATE_FILES)))
                .andExpect(status().isOk());
        return challenge;
    }

    @Test
    void theDefaultStartWaitsForTheWorkspaceAndAnswersItsRealData() throws Exception {        String challenge = certifiedChallenge();
        String attempt = UUID.randomUUID().toString();

        mockMvc.perform(post(ATTEMPTS).headers(service("MS,practical-challenge.attempt.write"))
                        .contentType(MediaType.APPLICATION_JSON).content(attemptBody(attempt, challenge)))
                .andExpect(status().isCreated())
                .andExpect(header().doesNotExist("Preference-Applied"))
                .andExpect(jsonPath("$.status").value("STARTED"))
                .andExpect(jsonPath("$.version_commit_sha").isNotEmpty());

        assertThat(column("provisioning_status", attempt)).isEqualTo("READY");

        assertThat(column("repository_url", attempt))
                .isEqualTo("local://" + repositoryNameOf(attempt));
        assertThat(column("provisioning_error_code", attempt)).isNull();
        assertThat(bindingsOf(attempt)).isEqualTo(1);
        assertThat(provider.repositoryCount(repositoryNameOf(attempt))).isEqualTo(1);
    }

    @Test
    void preferRespondAsyncAnswersAtOnceAndTheWorkspaceBecomesReadyInTheBackground() throws Exception {
        String challenge = certifiedChallenge();
        String attempt = UUID.randomUUID().toString();

        mockMvc.perform(post(ATTEMPTS).headers(service("MS,practical-challenge.attempt.write"))
                        .header("Prefer", "respond-async")
                        .contentType(MediaType.APPLICATION_JSON).content(attemptBody(attempt, challenge)))
                .andExpect(status().isCreated())
                .andExpect(header().string("Preference-Applied", "respond-async"))
                .andExpect(jsonPath("$.status").value("STARTED"))
                .andExpect(jsonPath("$.version_commit_sha").value(nullValue()));

        awaitStatus(attempt, "READY");
        assertThat(column("repository_url", attempt)).isEqualTo("local://" + repositoryNameOf(attempt));
        assertThat(bindingsOf(attempt)).isEqualTo(1);
        assertThat(provider.repositoryCount(repositoryNameOf(attempt))).isEqualTo(1);

        mockMvc.perform(post(ATTEMPTS).headers(service("MS,practical-challenge.attempt.write"))
                        .header("Prefer", "respond-async")
                        .contentType(MediaType.APPLICATION_JSON).content(attemptBody(attempt, challenge)))
                .andExpect(status().isCreated())
                .andExpect(header().string("Preference-Applied", "respond-async"))
                .andExpect(jsonPath("$.version_commit_sha").isNotEmpty());
    }

    @Test
    void aStartThatTimesOutWhileProvisioningAnswersARetryable503AndAReplayResumesTheSameRow() throws Exception {
        String challenge = certifiedChallenge();
        String attempt = UUID.randomUUID().toString();
        insertQueuedAttempt(attempt, challenge);
        Instant now = Instant.now();
        // A live lease nobody renews: the row stays PROVISIONING for the whole wait.
        assertThat(attemptRepository.claimForProvisioning(attempt,
                ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus.PROVISIONING, now, now.plusSeconds(30), "token-live",
                5)).isEqualTo(1);

        mockMvc.perform(post(ATTEMPTS).headers(service("MS,practical-challenge.attempt.write"))
                        .contentType(MediaType.APPLICATION_JSON).content(attemptBody(attempt, challenge)))
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().string("Retry-After", "3"))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/workspace-provisioning"));

        assertThat(provider.repositoryCount(repositoryNameOf(attempt))).isZero();
        // The lease expires and the job runs: the replay answers the same row, now READY.
        jdbcTemplate.update("update attempts set provisioning_claimed_until = null where attempt_id = ?", attempt);
        mockMvc.perform(post(ATTEMPTS).headers(service("MS,practical-challenge.attempt.write"))
                        .contentType(MediaType.APPLICATION_JSON).content(attemptBody(attempt, challenge)))
                .andExpect(status().isServiceUnavailable());
        assertThat(sweeper.sweep()).isGreaterThanOrEqualTo(1);
        mockMvc.perform(post(ATTEMPTS).headers(service("MS,practical-challenge.attempt.write"))
                        .contentType(MediaType.APPLICATION_JSON).content(attemptBody(attempt, challenge)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(attempt))
                .andExpect(jsonPath("$.version_commit_sha").isNotEmpty());
        assertThat(provider.repositoryCount(repositoryNameOf(attempt))).isEqualTo(1);
        assertThat(bindingsOf(attempt)).isEqualTo(1);
    }

    @Test
    void aReplayOfAFailedAttemptQueuesItAgainAndReachesReady() throws Exception {
        String challenge = certifiedChallenge();
        String attempt = UUID.randomUUID().toString();
        insertQueuedAttempt(attempt, challenge);
        forceStatus(attempt, "FAILED", "SERVICE_UNAVAILABLE");

        mockMvc.perform(post(ATTEMPTS).headers(service("MS,practical-challenge.attempt.write"))
                        .contentType(MediaType.APPLICATION_JSON).content(attemptBody(attempt, challenge)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.version_commit_sha").isNotEmpty());

        assertThat(column("provisioning_status", attempt)).isEqualTo("READY");
        assertThat(column("provisioning_error_code", attempt)).isNull();
    }

    @Test
    void aReplayWithAnotherStudentOrChallengeIsAConflict() throws Exception {
        String challenge = certifiedChallenge();
        String attempt = UUID.randomUUID().toString();
        mockMvc.perform(post(ATTEMPTS).headers(service("MS,practical-challenge.attempt.write"))
                        .contentType(MediaType.APPLICATION_JSON).content(attemptBody(attempt, challenge)))
                .andExpect(status().isCreated());

        mockMvc.perform(post(ATTEMPTS).headers(service("MS,practical-challenge.attempt.write"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"attempt_id\":\"" + attempt + "\",\"practical_challenge_id\":\"" + challenge
                                + "\",\"student_id\":\"" + UUID.randomUUID() + "\",\"course_cohort_id\":\""
                                + COURSE_COHORT_ID + "\"}"))
                .andExpect(status().isConflict());
        mockMvc.perform(post(ATTEMPTS).headers(service("MS,practical-challenge.attempt.write"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(attemptBody(attempt, UUID.randomUUID().toString())))
                .andExpect(status().isConflict());
    }

    @Test
    void theProvisioningStatusReportsThePhaseOfTheWorkspace() throws Exception {
        String challenge = certifiedChallenge();
        String attempt = UUID.randomUUID().toString();
        mockMvc.perform(post(ATTEMPTS).headers(service("MS,practical-challenge.attempt.write"))
                        .contentType(MediaType.APPLICATION_JSON).content(attemptBody(attempt, challenge)))
                .andExpect(status().isCreated());
        awaitStatus(attempt, "READY");
        String repositoryName = repositoryNameOf(attempt);

        mockMvc.perform(get(ATTEMPTS + "/" + attempt + "/provisioning-status")
                        .headers(service("MS,practical-challenge.attempt.read")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("READY"))
                .andExpect(jsonPath("$.workspace_ready").value(true))
                .andExpect(jsonPath("$.failure_code").doesNotExist())
                .andExpect(jsonPath("$.repository_url").value("local://" + repositoryName))
                .andExpect(jsonPath("$.version_commit_sha").isNotEmpty());

        forceStatus(attempt, "PROVISIONING", null);
        mockMvc.perform(get(ATTEMPTS + "/" + attempt + "/provisioning-status")
                        .headers(service("MS,practical-challenge.attempt.read")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PROVISIONING"))
                .andExpect(jsonPath("$.workspace_ready").value(false))
                .andExpect(jsonPath("$.repository_url").value(nullValue()))
                .andExpect(jsonPath("$.version_commit_sha").value(nullValue()));

        forceStatus(attempt, "FAILED", "SERVICE_UNAVAILABLE");
        mockMvc.perform(get(ATTEMPTS + "/" + attempt + "/provisioning-status")
                        .headers(service("MS,practical-challenge.attempt.read")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("FAILED"))
                .andExpect(jsonPath("$.workspace_ready").value(false))
                .andExpect(jsonPath("$.failure_code").value("SERVICE_UNAVAILABLE"));
    }

    @Test
    void theSessionStatusCarriesTheWorkspacePhaseForTheStudent() throws Exception {
        String challenge = certifiedChallenge();
        String attempt = UUID.randomUUID().toString();
        mockMvc.perform(post(ATTEMPTS).headers(service("MS,practical-challenge.attempt.write"))
                        .contentType(MediaType.APPLICATION_JSON).content(attemptBody(attempt, challenge)))
                .andExpect(status().isCreated());
        awaitStatus(attempt, "READY");

        mockMvc.perform(get(SESSION_STATUS + attempt + "/session-status").headers(user(STUDENT_ID, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.workspace_status").value("READY"));

        forceStatus(attempt, "PROVISIONING", null);
        mockMvc.perform(get(SESSION_STATUS + attempt + "/session-status").headers(user(STUDENT_ID, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.workspace_status").value("PROVISIONING"));

        forceStatus(attempt, "FAILED", "SERVICE_UNAVAILABLE");
        mockMvc.perform(get(SESSION_STATUS + attempt + "/session-status").headers(user(STUDENT_ID, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.workspace_status").value("FAILED"));
    }

    @Test
    void pairingIsAllowedWhileTheWorkspaceIsBeingPreparedAndRefusedOnceItFailed() throws Exception {
        String challenge = certifiedChallenge();
        String provisioning = UUID.randomUUID().toString();
        insertQueuedAttempt(provisioning, challenge);

        mockMvc.perform(post("/api/practical-challenge/assessment/attempts/" + provisioning + "/pairing-codes")
                        .headers(user(STUDENT_ID, "STUDENT")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").isNotEmpty());

        String failed = UUID.randomUUID().toString();
        insertQueuedAttempt(failed, challenge);
        forceStatus(failed, "FAILED", "SERVICE_UNAVAILABLE");

        mockMvc.perform(post("/api/practical-challenge/assessment/attempts/" + failed + "/pairing-codes")
                        .headers(user(STUDENT_ID, "STUDENT")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/environment-not-eligible"));
    }

    @Test
    void theReplayOfAStartIsIdempotentAndNeverProvisionsTwice() throws Exception {
        String challenge = certifiedChallenge();
        String attempt = UUID.randomUUID().toString();

        mockMvc.perform(post(ATTEMPTS).headers(service("MS,practical-challenge.attempt.write"))
                        .contentType(MediaType.APPLICATION_JSON).content(attemptBody(attempt, challenge)))
                .andExpect(status().isCreated());
        mockMvc.perform(post(ATTEMPTS).headers(service("MS,practical-challenge.attempt.write"))
                        .contentType(MediaType.APPLICATION_JSON).content(attemptBody(attempt, challenge)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(attempt));

        awaitStatus(attempt, "READY");
        assertThat(bindingsOf(attempt)).isEqualTo(1);
        assertThat(provider.repositoryCount(repositoryNameOf(attempt))).isEqualTo(1);
    }

    @Test
    void theSweeperRecoversAQueuedAttemptAndTheLeasePreventsADoubleRun() throws Exception {
        String challenge = certifiedChallenge();
        String attempt = UUID.randomUUID().toString();
        insertQueuedAttempt(attempt, challenge);

        assertThat(sweeper.sweep()).isGreaterThanOrEqualTo(1);

        awaitStatus(attempt, "READY");
        assertThat(bindingsOf(attempt)).isEqualTo(1);

        String claimed = UUID.randomUUID().toString();
        insertQueuedAttempt(claimed, challenge);
        java.time.Instant now = java.time.Instant.now();
        assertThat(attemptRepository.claimForProvisioning(claimed,
                ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus.PROVISIONING, now, now.plusSeconds(120),
                "token-live", 5)).isEqualTo(1);
        assertThat(attemptRepository.claimForProvisioning(claimed,
                ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus.PROVISIONING, now.plusSeconds(1),
                now.plusSeconds(120), "token-other", 5)).isZero();
    }

    @Test
    void aStaleRunCannotWriteTheRowOfALiveClaim() throws Exception {
        String challenge = certifiedChallenge();
        String attempt = UUID.randomUUID().toString();
        insertQueuedAttempt(attempt, challenge);
        java.time.Instant now = java.time.Instant.now();
        assertThat(attemptRepository.claimForProvisioning(attempt,
                ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus.PROVISIONING, now, now.plusSeconds(120),
                "token-live", 5)).isEqualTo(1);

        assertThat(attemptRepository.renewClaim(attempt,
                ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus.PROVISIONING, "token-stale",
                now.plusSeconds(300))).isZero();
        assertThat(attemptRepository.releaseForRetry(attempt,
                ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus.PROVISIONING, "token-stale",
                "SERVICE_UNAVAILABLE", now.plusSeconds(1), now)).isZero();
        assertThat(attemptRepository.markFailed(attempt,
                ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus.PROVISIONING,
                ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus.FAILED, "token-stale", "BAD_GATEWAY", now))
                .isZero();

        assertThat(column("provisioning_status", attempt)).isEqualTo("PROVISIONING");
        assertThat(column("provisioning_claim_token", attempt)).isEqualTo("token-live");
        assertThat(column("provisioning_error_code", attempt)).isNull();

        assertThat(attemptRepository.renewClaim(attempt,
                ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus.PROVISIONING, "token-live",
                now.plusSeconds(240))).isEqualTo(1);
        assertThat(attemptRepository.markFailed(attempt,
                ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus.PROVISIONING,
                ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus.FAILED, "token-live", "BAD_GATEWAY", now))
                .isEqualTo(1);
        assertThat(column("provisioning_status", attempt)).isEqualTo("FAILED");
        assertThat(column("provisioning_claim_token", attempt)).isNull();
    }

    @Test
    void aStaleRunCannotCompleteTheLiveClaim() throws Exception {
        String challenge = certifiedChallenge();
        String attempt = UUID.randomUUID().toString();
        insertQueuedAttempt(attempt, challenge);
        java.time.Instant now = java.time.Instant.now();
        assertThat(attemptRepository.claimForProvisioning(attempt,
                ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus.PROVISIONING, now, now.plusSeconds(120),
                "token-live", 5)).isEqualTo(1);

        ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity challengeEntity = challengeRepository
                .findById(challenge).orElseThrow();
        ar.edu.utn.frc.tup.p4.services.PreparedTemplateBinding prepared = bindings.prepare(challengeEntity,
                new ar.edu.utn.frc.tup.p4.workspace.application.port.ResolvedBaseTemplate(
                        challengeEntity.getRepositoryUrl(), challengeEntity.getVersionCommitSha()));
        ar.edu.utn.frc.tup.p4.workspace.domain.VerifiedTemplateSnapshot verified =
                new ar.edu.utn.frc.tup.p4.workspace.domain.VerifiedTemplateSnapshot(
                        challengeEntity.getVersionCommitSha(), "stale-head", "stale-tree");
        ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceRepository workspace =
                new ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceRepository("repo-stale",
                        "local://stale-workspace", "main", "stale-head");

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> bindings.completeProvisioning(attempt, prepared,
                        verified, workspace, "token-stale"))
                .isInstanceOf(ar.edu.utn.frc.tup.p4.workspace.domain.exception.RepositoryConflictException.class);
        // A missing or blank token is never an owner either.
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> bindings.completeProvisioning(attempt, prepared,
                        verified, workspace, null))
                .isInstanceOf(ar.edu.utn.frc.tup.p4.workspace.domain.exception.RepositoryConflictException.class);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> bindings.completeProvisioning(attempt, prepared,
                        verified, workspace, " "))
                .isInstanceOf(ar.edu.utn.frc.tup.p4.workspace.domain.exception.RepositoryConflictException.class);
        assertThat(column("provisioning_status", attempt)).isEqualTo("PROVISIONING");
        assertThat(column("provisioning_claim_token", attempt)).isEqualTo("token-live");
    }

    @Autowired
    private ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository attemptRepository;

    @Autowired
    private ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository challengeRepository;

    @Autowired
    private ar.edu.utn.frc.tup.p4.services.AttemptTemplateBindingService bindings;

    private String certifiedChallenge() throws Exception {
        return certifiedChallenge("Read two numbers and print their sum.");
    }

    private String certifiedChallenge(String statement) throws Exception {
        String challenge = UUID.randomUUID().toString();
        mockMvc.perform(post(CHALLENGES).headers(user("10000000-0000-4000-8000-000000000020", "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"challenge_id\":\"" + challenge
                                + "\",\"title\":\"Add two numbers\","
                                + "\"statement\":\"" + statement + "\","
                                + "\"difficulty\":\"BASIC\",\"type\":\"ALGORITHMS_WITH_AUTOMATIC_TESTS\","
                                + "\"language\":\"JAVA\",\"course_id\":\"" + COURSE_ID + "\"}"))
                .andExpect(status().isCreated());
        awaitChallengeReady(challenge);
        org.springframework.http.HttpHeaders headers = user("10000000-0000-4000-8000-000000000020", "PROFESSOR");
        mockMvc.perform(post(CHALLENGES + "/" + challenge + "/template/sync")
                        .headers(headers)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(ar.edu.utn.frc.tup.p4.workspace.support.TemplateSyncRequests.body(
                                mockMvc, CHALLENGES, challenge, headers, TEMPLATE_FILES)))
                .andExpect(status().isOk());
        return challenge;
    }

    private void insertQueuedAttempt(String attempt, String challenge) {
        jdbcTemplate.update("insert into attempts (attempt_id, practical_challenge_id, "
                + "organization_id, creation_datetime, student_id, student_legajo, author_login, "
                + "author_email, course_cohort_id, "
                + "provisioning_status, provisioning_attempts, dispatch_pending, llm_allowed) "
                + "values (?, ?, ?, ?, ?, ?, ?, ?, ?, 'PROVISIONING', 0, false, false)",
                attempt, challenge, ORGANIZATION_ID, java.sql.Timestamp.from(java.time.Instant.now()),
                STUDENT_ID, LEGAJO,
                STUDENT_ID, "student@example.edu", COURSE_COHORT_ID);
        AttemptRepositoryName reserved = namingService.reserveAttemptName(attempt, challenge, STUDENT_ID, LEGAJO);
        jdbcTemplate.update("update attempts set repository_name = ?, attempt_ordinal = ? where attempt_id = ?",
                reserved.name(), reserved.ordinal(), attempt);
    }

    private String repositoryNameOf(String attempt) {
        return jdbcTemplate.queryForObject(
                "select repository_name from attempts where attempt_id = ?", String.class, attempt);
    }

    private void forceStatus(String attempt, String status, String errorCode) {
        jdbcTemplate.update("update attempts set provisioning_status = ?, provisioning_error_code = ?, "
                + "provisioning_claimed_until = null where attempt_id = ?", status, errorCode, attempt);
    }

    private int bindingsOf(String attempt) {
        Integer count = jdbcTemplate.queryForObject(
                "select count(*) from attempt_template_bindings where attempt_id = ?", Integer.class, attempt);
        return count == null ? 0 : count;
    }

    private Object column(String column, String attempt) {
        return jdbcTemplate.queryForObject(
                "select " + column + " from attempts where attempt_id = ?", Object.class, attempt);
    }

    private void awaitStatus(String attempt, String expected) {
        Awaitility.await().atMost(java.time.Duration.ofSeconds(10)).pollInterval(java.time.Duration.ofMillis(25))
                .untilAsserted(() -> assertThat(column("provisioning_status", attempt))
                        .as("attempt %s never reached %s", attempt, expected)
                        .isEqualTo(expected));
    }

    /** Creates a challenge and waits for its background provisioning before the tests certify its template. */
    private void awaitChallengeReady(String challenge) {
        Awaitility.await().atMost(java.time.Duration.ofSeconds(10)).pollInterval(java.time.Duration.ofMillis(25))
                .untilAsserted(() -> assertThat(jdbcTemplate.queryForObject(
                        "select provisioning_status from practical_challenges where practical_challenge_id = ?",
                        String.class, challenge)).isEqualTo("READY"));
    }

    private String attemptBody(String attempt, String challenge) {
        return "{\"attempt_id\":\"" + attempt + "\",\"practical_challenge_id\":\"" + challenge + "\","
                + "\"student_id\":\"" + STUDENT_ID + "\",\"course_cohort_id\":\"" + COURSE_COHORT_ID + "\"}";
    }

    private HttpHeaders user(String userId, String roles) {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "user");
        headers.add(IdentityHeaders.USER_ID, userId);
        headers.add(IdentityHeaders.USER_ROLES, roles);
        headers.add(IdentityHeaders.ORGANIZATION_ID, ORGANIZATION_ID);
        return headers;
    }

    private HttpHeaders service(String scopes) {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "service");
        headers.add(IdentityHeaders.SERVICE_ID, "attempts-service");
        headers.add(IdentityHeaders.SERVICE_SCOPES, scopes);
        headers.add(IdentityHeaders.ORGANIZATION_ID, ORGANIZATION_ID);
        return headers;
    }
}
