package ar.edu.utn.frc.tup.p4.workspace.web;

import ar.edu.utn.frc.tup.p4.authz.PermissionSnapshot;
import ar.edu.utn.frc.tup.p4.authz.PermissionSource;
import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.dtos.PracticalChallengeRequest;
import ar.edu.utn.frc.tup.p4.enginestub.ChallengeEngineClient;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.enums.Difficulty;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.services.PracticalChallengeCatalog;
import ar.edu.utn.frc.tup.p4.workspace.provisioning.ChallengeProvisioningSweeper;
import ar.edu.utn.frc.tup.p4.workspace.support.TestGitProviderConfiguration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.awaitility.Awaitility;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end check of the asynchronous challenge provisioning:
 * the fast creation, the status and retry endpoints, the snapshot-served
 * template files, the guards and the sweeper, through the real security chain,
 * the real services, H2 and the in-memory provider.
 */
@SpringBootTest(properties = {
        "app.git.default-provider=local",
        "authz.mode=on",
        "app.git.github.base-template-repository=https://git.test/org/base-template",
        "app.git.github.base-template-commit-sha=aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
        "app.challenges.provisioning.sweeper-interval=PT1H"
})
@AutoConfigureMockMvc
@Import(TestGitProviderConfiguration.class)
@SuppressWarnings("PMD.CommentSize")
class ChallengeProvisioningIntegrationTest {

    private static final Set<String> PROFESSOR_PERMISSIONS = Set.of(
            "practical-challenge.challenge.read",
            "practical-challenge.challenge.write",
            "practical-challenge.challenge-authoring.read",
            "practical-challenge.reference-solution.read",
            "practical-challenge.reference-solution.write");

    private static final String BASE_PATH = "/api/practical-challenge/challenges";
    private static final String COURSE_ID = "course-1";
    private static final String ORGANIZATION_ID = "7e570000-0000-4000-8000-000000000001";
    private static final UUID STUDENT_ID = UUID.fromString("10000000-0000-4000-8000-000000000003");
    private static final int MAX_ATTEMPTS = 5;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PracticalChallengeCatalog catalog;

    @Autowired
    private ChallengeProvisioningSweeper sweeper;

    @Autowired
    private PracticalChallengeJpaRepository repository;

    @Autowired
    private ChallengeEngineClient engineClient;

    @MockitoBean
    private PermissionSource permissionSource;

    @MockitoBean
    private ServiceTokenProvider serviceTokenProvider;

    @BeforeEach
    void grantsProvisioningPermissionsToAuthenticatedUsers() {
        when(permissionSource.load(any(UUID.class))).thenAnswer(invocation -> {
            UUID principalId = invocation.getArgument(0);
            Set<String> permissions = STUDENT_ID.equals(principalId) ? Set.of() : PROFESSOR_PERMISSIONS;
            return new PermissionSnapshot(principalId, UUID.fromString(ORGANIZATION_ID), 1,
                    permissions);
        });
    }

    @Test
    void theFastCreationAnswers201AndTheRepositoryBecomesReadyInTheBackground() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challenge = UUID.randomUUID().toString();

        mockMvc.perform(create(challenge, professor))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.provisioning_status").value("PROVISIONING"))
                .andExpect(jsonPath("$.provisioning_error_code").doesNotExist())
                .andExpect(jsonPath("$.repository_url").value(nullValue()))
                .andExpect(jsonPath("$.version_commit_sha").value(nullValue()));

        awaitStatus(challenge, ProvisioningStatus.READY);

        assertThat((String) column("repository_url", challenge))
                .startsWith("local://add-two-numbers-")
                .doesNotContain(challenge);
        assertThat(column("version_commit_sha", challenge)).isEqualTo("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa");
        assertThat(column("sanitized_template_commit_sha", challenge))
                .isEqualTo(column("version_commit_sha", challenge));
        assertThat(column("provisioning_baseline_matches", challenge)).isEqualTo(true);
    }

    @Test
    void theStatusEndpointDescribesAProvisioningChallenge() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challenge = queue(UUID.randomUUID().toString(), professor, ProvisioningStatus.PROVISIONING,
                null, Instant.now().plusSeconds(3600));

        mockMvc.perform(get(BASE_PATH + "/" + challenge + "/provisioning-status").headers(user(professor, "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.challenge_id").value(challenge))
                .andExpect(jsonPath("$.status").value("PROVISIONING"))
                .andExpect(jsonPath("$.retryable").value(false))
                .andExpect(jsonPath("$.error_code").value(nullValue()))
                .andExpect(jsonPath("$.baseline_matches").value(nullValue()))
                .andExpect(jsonPath("$.updated_at").isNotEmpty());

        mockMvc.perform(get(BASE_PATH + "/" + challenge + "/provisioning-status")
                        .headers(service("MS,practical-challenge.ping.read,"
                                + "practical-challenge.challenge-authoring.read")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PROVISIONING"));
        mockMvc.perform(get(BASE_PATH + "/" + challenge + "/provisioning-status").headers(user("10000000-0000-4000-8000-000000000007", "PROFESSOR")))
                .andExpect(status().isNotFound());
        mockMvc.perform(get(BASE_PATH + "/" + challenge + "/provisioning-status")
                        .headers(user(STUDENT_ID.toString(), "STUDENT")))
                .andExpect(status().isForbidden());
    }

    @Test
    void theStatusEndpointReportsAFailedChallengeAndWhetherARetryMayHelp() throws Exception {
        String professor = UUID.randomUUID().toString();
        String retryable = queue(UUID.randomUUID().toString(), professor, ProvisioningStatus.FAILED,
                "PRACTICAL_GIT_PROVIDER_RATE_LIMITED", null);
        String permanent = queue(UUID.randomUUID().toString(), professor, ProvisioningStatus.FAILED,
                "BAD_GATEWAY", null);

        mockMvc.perform(get(BASE_PATH + "/" + retryable + "/provisioning-status").headers(user(professor, "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("FAILED"))
                .andExpect(jsonPath("$.retryable").value(true))
                .andExpect(jsonPath("$.error_code").value("PRACTICAL_GIT_PROVIDER_RATE_LIMITED"))
                .andExpect(jsonPath("$.baseline_matches").value(nullValue()));

        mockMvc.perform(get(BASE_PATH + "/" + permanent + "/provisioning-status").headers(user(professor, "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.retryable").value(false));
    }

    @Test
    void theStatusEndpointReportsTheBaselineOnceReady() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challenge = queue(UUID.randomUUID().toString(), professor, ProvisioningStatus.READY, null, null);
        jdbcTemplate.update("update practical_challenges set provisioning_baseline_matches = false, "
                + "version_commit_sha = 'ready-sha' where practical_challenge_id = ?", challenge);

        mockMvc.perform(get(BASE_PATH + "/" + challenge + "/provisioning-status").headers(user(professor, "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("READY"))
                .andExpect(jsonPath("$.baseline_matches").value(false));
    }

    @Test
    void theDetailCarriesTheProvisioningState() throws Exception {
        String professor = UUID.randomUUID().toString();
        String provisioning = queue(UUID.randomUUID().toString(), professor, ProvisioningStatus.PROVISIONING,
                null, Instant.now().plusSeconds(3600));
        String failed = queue(UUID.randomUUID().toString(), professor, ProvisioningStatus.FAILED, "BAD_GATEWAY", null);

        mockMvc.perform(get(BASE_PATH + "/" + provisioning).headers(user(professor, "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.provisioning_status").value("PROVISIONING"))
                .andExpect(jsonPath("$.provisioning_error_code").doesNotExist())
                .andExpect(jsonPath("$.repository_url").value(nullValue()))
                .andExpect(jsonPath("$.version_commit_sha").value(nullValue()));

        mockMvc.perform(get(BASE_PATH + "/" + failed).headers(user(professor, "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.provisioning_status").value("FAILED"))
                .andExpect(jsonPath("$.provisioning_error_code").value("BAD_GATEWAY"));
    }

    @Test
    void theTemplateFilesOfMainComeFromTheSnapshotWithItsHeaders() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challenge = queue(UUID.randomUUID().toString(), professor, ProvisioningStatus.PROVISIONING,
                null, Instant.now().plusSeconds(3600));

        mockMvc.perform(get(BASE_PATH + "/" + challenge + "/template/files?ref=main")
                        .headers(user(professor, "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Template-Source", "SNAPSHOT"))
                .andExpect(header().string("X-Template-Snapshot-Id", "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].path").value("template/Main.java"));

        mockMvc.perform(get(BASE_PATH + "/" + challenge + "/template/files?ref=tests")
                        .headers(user(professor, "PROFESSOR")))
                .andExpect(status().isConflict())
                .andExpect(header().string("Retry-After", "3"))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/challenge-provisioning"))
                .andExpect(jsonPath("$.code").value("PRACTICAL_CHALLENGE_PROVISIONING"))
                .andExpect(jsonPath("$.params.provisioningStatus").value("PROVISIONING"));
    }

    @Test
    void aFailedChallengeRefusesEveryRepositoryReadWithoutARetryHint() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challenge = queue(UUID.randomUUID().toString(), professor, ProvisioningStatus.FAILED, "BAD_GATEWAY", null);

        mockMvc.perform(get(BASE_PATH + "/" + challenge + "/template/files?ref=main")
                        .headers(user(professor, "PROFESSOR")))
                .andExpect(status().isConflict())
                .andExpect(header().doesNotExist("Retry-After"))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/challenge-provisioning"));
    }

    @Test
    void theTemplateSyncIsRefusedWhileTheRepositoryDoesNotExist() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challenge = queue(UUID.randomUUID().toString(), professor, ProvisioningStatus.PROVISIONING,
                null, Instant.now().plusSeconds(3600));

        mockMvc.perform(post(BASE_PATH + "/" + challenge + "/template/sync")
                        .headers(user(professor, "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"files\":[{\"path\":\"README.md\",\"content\":\"# x\"}],"
                                + "\"deleted_paths\":[],\"commit_message\":\"Save content\","
                                + "\"expected_refs\":[{\"ref\":\"refs/heads/main\","
                                + "\"sha\":\"" + "a".repeat(40) + "\"}]}"))
                .andExpect(status().isConflict())
                .andExpect(header().string("Retry-After", "3"))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/challenge-provisioning"));
    }

    @Test
    void theContentStatusAnswersIncompleteToTheProfessorWhileTheRepositoryDoesNotExist() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challenge = queue(UUID.randomUUID().toString(), professor, ProvisioningStatus.PROVISIONING,
                null, Instant.now().plusSeconds(3600));

        mockMvc.perform(get(BASE_PATH + "/" + challenge + "/content/status").headers(user(professor, "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.complete").value(false))
                .andExpect(jsonPath("$.missing[0]").value("template-repository"));
    }

    @Test
    void theContentStatusAnswersIncompleteForASqlChallengeWhileItsRepositoryIsProvisioned() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challenge = queue(UUID.randomUUID().toString(), professor, ProvisioningStatus.PROVISIONING,
                null, Instant.now().plusSeconds(3600), ChallengeType.SQL_QUERY, ProgrammingLanguage.SQL);

        mockMvc.perform(get(BASE_PATH + "/" + challenge + "/content/status").headers(user(professor, "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.complete").value(false))
                .andExpect(jsonPath("$.missing[0]").value("template-repository"));
    }

    @Test
    void theContentStatusStillRefusesAFailedChallengeToTheProfessor() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challenge = queue(UUID.randomUUID().toString(), professor, ProvisioningStatus.FAILED,
                "BAD_GATEWAY", null);

        mockMvc.perform(get(BASE_PATH + "/" + challenge + "/content/status").headers(user(professor, "PROFESSOR")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/challenge-provisioning"))
                .andExpect(jsonPath("$.params.provisioningStatus").value("FAILED"));
    }

    @Test
    void theContentStatusStillChecksOwnershipWhileProvisioning() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challenge = queue(UUID.randomUUID().toString(), professor, ProvisioningStatus.PROVISIONING,
                null, Instant.now().plusSeconds(3600));

        mockMvc.perform(get(BASE_PATH + "/" + challenge + "/content/status")
                        .headers(user(UUID.randomUUID().toString(), "PROFESSOR")))
                .andExpect(status().isNotFound());
        mockMvc.perform(get(BASE_PATH + "/" + UUID.randomUUID() + "/content/status")
                        .headers(user(professor, "PROFESSOR")))
                .andExpect(status().isNotFound());
    }

    @Test
    void theContentChecksOfThePlatformAnswerIncompleteInsteadOfAConflictWhileProvisioning() throws Exception {
        String professor = UUID.randomUUID().toString();
        String provisioning = queue(UUID.randomUUID().toString(), professor, ProvisioningStatus.PROVISIONING,
                null, Instant.now().plusSeconds(3600));
        String failed = queue(UUID.randomUUID().toString(), professor, ProvisioningStatus.FAILED, "BAD_GATEWAY", null);

        mockMvc.perform(get(BASE_PATH + "/" + provisioning + "/content/status")
                        .headers(service("MS,practical-challenge.ping.read,"
                                + "practical-challenge.challenge-authoring.read")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.complete").value(false))
                .andExpect(jsonPath("$.missing[0]").value("template-repository"));
        mockMvc.perform(get(BASE_PATH + "/" + provisioning + "/content-exists")
                        .headers(service("MS,practical-challenge.ping.read,"
                                + "practical-challenge.challenge-authoring.read")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content_exists").value(false));
        mockMvc.perform(get(BASE_PATH + "/" + failed + "/content-exists")
                        .headers(service("MS,practical-challenge.ping.read,"
                                + "practical-challenge.challenge-authoring.read")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content_exists").value(false));
    }

    @Test
    void theReferenceSolutionConfirmWaitsWhileTheRepositoryIsBeingCreated() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challenge = queue(UUID.randomUUID().toString(), professor, ProvisioningStatus.PROVISIONING,
                null, Instant.now().plusSeconds(3600));

        mockMvc.perform(post(BASE_PATH + "/" + challenge + "/reference-solution/revisions")
                        .headers(user(professor, "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(confirmBody(null, null)))
                .andExpect(status().isConflict())
                .andExpect(header().string("Retry-After", "3"))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/challenge-provisioning"))
                .andExpect(jsonPath("$.code").value("PRACTICAL_CHALLENGE_PROVISIONING"))
                .andExpect(jsonPath("$.params.provisioningStatus").value("PROVISIONING"));
    }

    @Test
    void aFailedChallengeRefusesTheReferenceSolutionConfirmWithoutARetryHint() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challenge = queue(UUID.randomUUID().toString(), professor, ProvisioningStatus.FAILED,
                "BAD_GATEWAY", null);

        mockMvc.perform(post(BASE_PATH + "/" + challenge + "/reference-solution/revisions")
                        .headers(user(professor, "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(confirmBody(null, null)))
                .andExpect(status().isConflict())
                .andExpect(header().doesNotExist("Retry-After"))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/challenge-provisioning"))
                .andExpect(jsonPath("$.params.provisioningStatus").value("FAILED"));
    }

    @Test
    void theReferenceSolutionConfirmSucceedsOnceTheRepositoryIsReady() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challenge = UUID.randomUUID().toString();

        mockMvc.perform(create(challenge, professor)).andExpect(status().isCreated());
        awaitStatus(challenge, ProvisioningStatus.READY);
        JsonNode snapshot = objectMapper.readTree(mockMvc.perform(
                get(BASE_PATH + "/" + challenge + "/reference-solution").headers(user(professor, "PROFESSOR")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());

        mockMvc.perform(post(BASE_PATH + "/" + challenge + "/reference-solution/revisions")
                        .headers(user(professor, "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(confirmBody(snapshot.get("template_commit_sha").asText(),
                                snapshot.get("statement_hash").asText())))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.state").value("READY"))
                .andExpect(jsonPath("$.revision.revision_number").value(1));
    }

    @Test
    void theStatementPatchIsAllowedAsADatabaseOnlyWrite() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challenge = queue(UUID.randomUUID().toString(), professor, ProvisioningStatus.PROVISIONING,
                null, Instant.now().plusSeconds(3600));

        mockMvc.perform(patch(BASE_PATH + "/" + challenge)
                        .headers(user(professor, "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"statement\":\"A new statement\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.statement").value("A new statement"))
                .andExpect(jsonPath("$.provisioning_status").value("PROVISIONING"));

        assertThat(column("statement", challenge)).isEqualTo("A new statement");
        assertThat(column("provisioning_status", challenge)).isEqualTo("PROVISIONING");
    }

    @Test
    void theRetryEndpointRequeuesAFailedChallenge() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challenge = queue(UUID.randomUUID().toString(), professor, ProvisioningStatus.FAILED, "BAD_GATEWAY", null);

        mockMvc.perform(post(BASE_PATH + "/" + challenge + "/provisioning/retry")
                        .headers(user(professor, "PROFESSOR")))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("PROVISIONING"))
                .andExpect(jsonPath("$.error_code").value(nullValue()));

        awaitStatus(challenge, ProvisioningStatus.READY);
    }

    @Test
    void theRetryEndpointRefusesAChallengeThatDidNotFail() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challenge = queue(UUID.randomUUID().toString(), professor, ProvisioningStatus.PROVISIONING,
                null, Instant.now().plusSeconds(3600));

        mockMvc.perform(post(BASE_PATH + "/" + challenge + "/provisioning/retry")
                        .headers(user(professor, "PROFESSOR")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/challenge-not-failed"))
                .andExpect(jsonPath("$.code").value("PRACTICAL_CHALLENGE_NOT_FAILED"));
    }

    @Test
    void theRetryEndpointIsRateLimited() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challenge = queue(UUID.randomUUID().toString(), professor, ProvisioningStatus.FAILED, "BAD_GATEWAY", null);

        for (int retry = 0; retry < 3; retry++) {
            forceFailed(challenge);
            mockMvc.perform(post(BASE_PATH + "/" + challenge + "/provisioning/retry")
                            .headers(user(professor, "PROFESSOR")))
                    .andExpect(status().isAccepted());
        }

        forceFailed(challenge);
        mockMvc.perform(post(BASE_PATH + "/" + challenge + "/provisioning/retry")
                        .headers(user(professor, "PROFESSOR")))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", org.hamcrest.Matchers.notNullValue()))
                .andExpect(jsonPath("$.code").value("RATE_LIMITED"));
    }

    @Test
    void theSweeperRecoversAQueuedChallengeNobodyClaimed() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challenge = queue(UUID.randomUUID().toString(), professor, ProvisioningStatus.PROVISIONING, null, null);

        assertThat(sweeper.sweep()).isGreaterThanOrEqualTo(1);

        awaitStatus(challenge, ProvisioningStatus.READY);
        assertThat(column("version_commit_sha", challenge)).isEqualTo("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa");
    }

    @Test
    void theLeasePreventsTwoJobsFromProvisioningTheSameRow() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challenge = queue(UUID.randomUUID().toString(), professor, ProvisioningStatus.PROVISIONING, null, null);
        Instant now = Instant.now();

        assertThat(repository.claimForProvisioning(challenge, ProvisioningStatus.PROVISIONING, now,
                now.plusSeconds(120), "token-live", MAX_ATTEMPTS)).isEqualTo(1);
        assertThat(repository.claimForProvisioning(challenge, ProvisioningStatus.PROVISIONING,
                now.plusSeconds(1), now.plusSeconds(120), "token-other", MAX_ATTEMPTS)).isZero();
    }

    @Test
    void aStaleRunCannotWriteTheRowOfALiveClaim() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challenge = queue(UUID.randomUUID().toString(), professor, ProvisioningStatus.PROVISIONING, null, null);
        Instant now = Instant.now();
        assertThat(repository.claimForProvisioning(challenge, ProvisioningStatus.PROVISIONING, now,
                now.plusSeconds(120), "token-live", MAX_ATTEMPTS)).isEqualTo(1);

        assertThat(repository.renewClaim(challenge, ProvisioningStatus.PROVISIONING, "token-stale",
                now.plusSeconds(300))).isZero();
        assertThat(repository.releaseForRetry(challenge, ProvisioningStatus.PROVISIONING, "token-stale",
                "SERVICE_UNAVAILABLE", now.plusSeconds(1), now)).isZero();
        assertThat(repository.markFailed(challenge, ProvisioningStatus.PROVISIONING, ProvisioningStatus.FAILED,
                "token-stale", "BAD_GATEWAY", now)).isZero();
        assertThat(repository.markProvisioned(challenge, ProvisioningStatus.PROVISIONING, ProvisioningStatus.READY,
                "local://stale", "stale-sha", true, "tests-sha", "token-stale", now)).isZero();
        assertThat(column("provisioning_status", challenge)).isEqualTo("PROVISIONING");
        assertThat(column("provisioning_claim_token", challenge)).isEqualTo("token-live");
        assertThat(column("provisioning_error_code", challenge)).isNull();

        assertThat(repository.renewClaim(challenge, ProvisioningStatus.PROVISIONING, "token-live",
                now.plusSeconds(240))).isEqualTo(1);
        assertThat(repository.markProvisioned(challenge, ProvisioningStatus.PROVISIONING, ProvisioningStatus.READY,
                "local://live", "live-sha", true, "tests-sha", "token-live", now)).isEqualTo(1);
        assertThat(column("provisioning_status", challenge)).isEqualTo("READY");
        assertThat(column("provisioning_claim_token", challenge)).isNull();
        assertThat(column("version_commit_sha", challenge)).isEqualTo("live-sha");
        assertThat(column("sanitized_template_commit_sha", challenge)).isEqualTo("live-sha");
        assertThat(column("tests_version_commit_sha", challenge)).isEqualTo("tests-sha");
    }

    @Test
    void aRowThatUsedItsWholeAttemptBudgetIsNotClaimedAgainAndTheSweeperFailsIt() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challenge = queue(UUID.randomUUID().toString(), professor, ProvisioningStatus.PROVISIONING, null, null);
        jdbcTemplate.update("update practical_challenges set provisioning_attempts = ? where practical_challenge_id = ?",
                MAX_ATTEMPTS, challenge);

        assertThat(repository.claimForProvisioning(challenge, ProvisioningStatus.PROVISIONING, Instant.now(),
                Instant.now().plusSeconds(120), "token", MAX_ATTEMPTS)).isZero();
        sweeper.sweep();

        assertThat(column("provisioning_status", challenge)).isEqualTo("FAILED");
        assertThat(column("provisioning_error_code", challenge)).isEqualTo("INTERNAL_ERROR");
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder create(String challengeId,
            String professor) throws Exception {
        return post(BASE_PATH)
                .headers(user(professor, "PROFESSOR"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(new PracticalChallengeRequest(challengeId,
                        "Add two numbers", "Read two numbers and print their sum.", Difficulty.BASIC,
                        ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS, ProgrammingLanguage.JAVA, COURSE_ID)));
    }

    private static String confirmBody(String templateCommitSha, String statementHash) {
        return "{\"content\":\"public int add(int a,int b){return a+b;}\","
                + "\"base_revision_id\":null,\"template_commit_sha\":"
                + (templateCommitSha == null ? "null" : "\"" + templateCommitSha + "\"")
                + ",\"statement_hash\":"
                + (statementHash == null ? "null" : "\"" + statementHash + "\"") + "}";
    }

    private String queue(String challengeId, String professor, ProvisioningStatus status, String errorCode,
            Instant claimedUntil) {
        return queue(challengeId, professor, status, errorCode, claimedUntil,
                ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS, ProgrammingLanguage.JAVA);
    }

    private String queue(String challengeId, String professor, ProvisioningStatus status, String errorCode,
            Instant claimedUntil, ChallengeType challengeType, ProgrammingLanguage language) {
        ChallengeTypeEntity type = catalog.resolveType(challengeType, language);
        engineClient.registerReceivedChallenge(challengeId, "Add two numbers", Difficulty.BASIC);
        jdbcTemplate.update("insert into practical_challenges (practical_challenge_id, challenge_id, "
                + "challenge_type_id, statement, repository_url, version_commit_sha, user_creator_id, "
                + "creation_datetime, version, provisioning_status, provisioning_error_code, provisioning_attempts, "
                + "provisioning_updated_at, provisioning_claimed_until, organization_id, components_layout) "
                + "values (?, ?, ?, ?, ?, ?, ?, ?, 1, ?, ?, 0, ?, ?, ?, false)",
                challengeId, challengeId, type.getId(), "The statement",
                "local://challenge-" + challengeId + "-template",
                status == ProvisioningStatus.READY ? "ready-sha" : null,
                professor, Timestamp.from(Instant.now()), status.name(), errorCode,
                Timestamp.from(Instant.now()),
                claimedUntil == null ? null : Timestamp.from(claimedUntil), ORGANIZATION_ID);
        return challengeId;
    }

    private void forceFailed(String challengeId) {
        jdbcTemplate.update("update practical_challenges set provisioning_status = 'FAILED', "
                + "provisioning_error_code = 'BAD_GATEWAY', provisioning_claimed_until = null "
                + "where practical_challenge_id = ?", challengeId);
    }

    private void awaitStatus(String challengeId, ProvisioningStatus expected) {
        Awaitility.await().atMost(Duration.ofSeconds(10)).pollInterval(Duration.ofMillis(25))
                .untilAsserted(() -> assertThat(column("provisioning_status", challengeId))
                        .as("challenge %s never reached %s", challengeId, expected)
                        .isEqualTo(expected.name()));
    }

    private Object column(String column, String challengeId) {
        return jdbcTemplate.queryForObject(
                "select " + column + " from practical_challenges where practical_challenge_id = ?",
                Object.class, challengeId);
    }

    private HttpHeaders user(String userId, String roles) {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "user");
        headers.add(IdentityHeaders.USER_ID, userId);
        headers.add(IdentityHeaders.ORGANIZATION_ID, ORGANIZATION_ID);
        headers.add(IdentityHeaders.USER_ROLES, roles);
        return headers;
    }

    private HttpHeaders service(String scopes) {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "service");
        headers.add(IdentityHeaders.SERVICE_ID, "challenges-service");
        headers.add(IdentityHeaders.ORGANIZATION_ID, ORGANIZATION_ID);
        headers.add(IdentityHeaders.SERVICE_SCOPES, scopes);
        return headers;
    }
}
