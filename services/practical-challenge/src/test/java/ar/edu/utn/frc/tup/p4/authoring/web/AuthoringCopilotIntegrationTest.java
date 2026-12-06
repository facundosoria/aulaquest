package ar.edu.utn.frc.tup.p4.authoring.web;

import ar.edu.utn.frc.tup.p4.authoring.application.AuthoringWireJson;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort.TeachingMembership;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort.TeachingRole;
import ar.edu.utn.frc.tup.p4.authoring.application.port.out.CourseAuthoringPolicyPort;
import ar.edu.utn.frc.tup.p4.authoring.domain.AuthoringOperationEntity;
import ar.edu.utn.frc.tup.p4.authoring.domain.AuthoringProposalEntity;
import ar.edu.utn.frc.tup.p4.authoring.domain.AuthoringProposalStatus;
import ar.edu.utn.frc.tup.p4.authoring.domain.ChangeSet;
import ar.edu.utn.frc.tup.p4.authoring.domain.ChangeSetOperation;
import ar.edu.utn.frc.tup.p4.authoring.domain.exception.AuthoringException;
import ar.edu.utn.frc.tup.p4.authoring.repository.AuthoringOperationRepository;
import ar.edu.utn.frc.tup.p4.authoring.repository.AuthoringProposalRepository;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.infrastructure.HttpCourseCohortAdapter;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.support.ProvisionedChallenges;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import ar.edu.utn.frc.tup.p4.workspace.provisioning.ChallengeProvisioningService;
import ar.edu.utn.frc.tup.p4.workspace.support.TestGitProviderConfiguration;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jayway.jsonpath.JsonPath;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Web-level proof of the professor authoring workflow: durable operation,
 * idempotency, limits, ownership, fail-closed course gate and decisions that
 * never write Git. The LLM dispatcher is disabled so no M2M call is made.
 */
@SpringBootTest(properties = {
        "app.git.default-provider=local",
        "app.git.github.base-template-repository=https://git.test/org/base-template",
        "app.git.github.base-template-commit-sha=aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
        "app.authoring.llm.dispatch-enabled=false"
})
@AutoConfigureMockMvc
@Import(TestGitProviderConfiguration.class)
class AuthoringCopilotIntegrationTest {

    private static final String CHALLENGES = "/api/practical-challenge/challenges";

    private static final String COURSE_ID = "course-1";

    private static final String COHORT_ID = "cohort-authoring";

    private static final String MODIFIED_PATH = "template/starter/Main.java";

    private static final String CONTRACT_MAIN_PATH = "src/main/java/ar/edu/utn/Main.java";

    private static final String CONTRACT_HIDDEN_PATH =
            "tests/src/test/java/ar/edu/utn/hidden/MainHiddenTest.java";

    private static final String CONTRACT_MAIN_CONTENT = "class Main {\r\n  String label = \"\u00e1\";\r\n}\r\n";

    private static final String CONTRACT_SNAPSHOT_SHA =
            "e653b2e6d1ee58783afa5e4a6a497832fc3d570edcf101289105634e35d1b03d";

    private static final String CONTRACT_README_SHA =
            "0d00af7d08ef8045144cd6a3b2abcddd25413b2c1c10c1307bada61afb11a2df";

    private static final String CONTRACT_MAIN_SHA =
            "f8b132af13b2e8abb8980c8ea6849991b91dfa190147ee5d1c9a3f3281318bb0";

    private static final String CONTRACT_EMPTY_SHA =
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855";

    private static final String EMPTY_MANIFEST_SHA =
            "4f53cda18c2baa0c0354bb5f9a3ecbe5ed12ab4d8e11ba873c2f11161202b945";

    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private AuthoringOperationRepository operations;

    @Autowired
    private AuthoringProposalRepository proposals;

    @Autowired
    private PracticalChallengeJpaRepository challenges;

    @MockitoBean
    private CourseAuthoringPolicyPort coursePolicy;

    @MockitoBean
    private TeachingMembershipPort teachingMemberships;

    @MockitoBean
    private HttpCourseCohortAdapter courseCohorts;

    @MockitoSpyBean
    private WorkspaceService workspaceService;

    @MockitoSpyBean
    private ChallengeProvisioningService provisioning;

    @BeforeEach
    void allowsAuthoringByDefault() {
        reset(coursePolicy);
        when(teachingMemberships.teachingMembershipOf(anyString(), anyString())).thenAnswer(invocation ->
                Optional.of(new TeachingMembership(invocation.getArgument(0), invocation.getArgument(1),
                        TeachingRole.PROFESSOR)));
    }

    @Test
    void postCreatesOperationAndPollingShowsPendingDispatch() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challengeId = createChallengeAs(professor);
        String operationId = start(challengeId, professor, "key-create", "Add validation");

        mockMvc.perform(get(operationPath(challengeId, operationId)).headers(user(professor, "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.operation_id").value(operationId))
                .andExpect(jsonPath("$.status").value("PENDING_DISPATCH"))
                .andExpect(jsonPath("$.snapshot_sha256").isNotEmpty())
                .andExpect(jsonPath("$.snapshot").doesNotExist())
                .andExpect(jsonPath("$.instruction").doesNotExist());
    }

    @Test
    void draftStartPersistsAndRecoversTheExactContractSnapshot() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challengeId = createChallengeAs(professor);
        String revision = revisionOf(challengeId);
        clearInvocations(provisioning);
        String operationId = startDraft(challengeId, professor, "key-draft-contract", revision,
                contractDraftFiles());

        mockMvc.perform(get(operationPath(challengeId, operationId)).headers(user(professor, "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.base_revision").value(revision))
                .andExpect(jsonPath("$.snapshot_sha256").value(CONTRACT_SNAPSHOT_SHA))
                .andExpect(jsonPath("$.instruction").doesNotExist())
                .andExpect(jsonPath("$.snapshot").doesNotExist());

        mockMvc.perform(get(snapshotPath(challengeId, operationId)).headers(user(professor, "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(header().doesNotExist(HttpHeaders.ETAG))
                .andExpect(jsonPath("$.operation_id").value(operationId))
                .andExpect(jsonPath("$.challenge_id").value(challengeId))
                .andExpect(jsonPath("$.base_revision").value(revision))
                .andExpect(jsonPath("$.snapshot_sha256").value(CONTRACT_SNAPSHOT_SHA))
                .andExpect(jsonPath("$.files[0].path").value("README.md"))
                .andExpect(jsonPath("$.files[0].content").value("Draft only\n"))
                .andExpect(jsonPath("$.files[0].sha256").value(CONTRACT_README_SHA))
                .andExpect(jsonPath("$.files[1].path").value(CONTRACT_MAIN_PATH))
                .andExpect(jsonPath("$.files[1].content").value(CONTRACT_MAIN_CONTENT))
                .andExpect(jsonPath("$.files[1].sha256").value(CONTRACT_MAIN_SHA))
                .andExpect(jsonPath("$.files[2].path").value(CONTRACT_HIDDEN_PATH))
                .andExpect(jsonPath("$.files[2].content").value(""))
                .andExpect(jsonPath("$.files[2].sha256").value(CONTRACT_EMPTY_SHA))
                .andExpect(jsonPath("$.instruction").doesNotExist())
                .andExpect(jsonPath("$.proposal_id").doesNotExist());

        verify(provisioning, never()).professorTemplateFiles(any(), any(), any());
        verify(workspaceService, never()).syncTemplate(any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void draftStartAcceptsAGeneratedFileAboveTheModelOutputLimit() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challengeId = createChallengeAs(professor);
        String revision = revisionOf(challengeId);
        String lockfile = "x".repeat(192_814);

        String operationId = startDraft(challengeId, professor, "key-draft-lockfile", revision,
                List.of(Map.of("path", "frontend/package-lock.json", "content", lockfile)));

        String snapshot = mockMvc.perform(get(snapshotPath(challengeId, operationId))
                        .headers(user(professor, "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.files[0].path").value("frontend/package-lock.json"))
                .andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<String>read(snapshot, "$.files[0].content")).hasSize(192_814);
    }

    @Test
    void emptyDraftListProducesTheEmptyManifestAndNeverFallsBack() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challengeId = createChallengeAs(professor);
        String revision = revisionOf(challengeId);
        clearInvocations(provisioning);
        String operationId = startDraft(challengeId, professor, "key-empty-draft", revision, List.of());

        mockMvc.perform(get(operationPath(challengeId, operationId)).headers(user(professor, "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.snapshot_sha256").value(EMPTY_MANIFEST_SHA));
        mockMvc.perform(get(snapshotPath(challengeId, operationId)).headers(user(professor, "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.snapshot_sha256").value(EMPTY_MANIFEST_SHA))
                .andExpect(jsonPath("$.files").isEmpty());
        verify(provisioning, never()).professorTemplateFiles(any(), any(), any());
    }

    @Test
    void legacyOmittedDraftSnapshotIsRecoverable() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challengeId = createChallengeAs(professor);
        String revision = revisionOf(challengeId);
        clearInvocations(provisioning);
        String operationId = startLegacy(challengeId, professor, "key-legacy-omitted", revision, false);

        mockMvc.perform(get(snapshotPath(challengeId, operationId)).headers(user(professor, "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.snapshot_sha256").isNotEmpty())
                .andExpect(jsonPath("$.files[0].path").isNotEmpty());
        verify(provisioning).professorTemplateFiles(eq(challengeId), eq(professor), eq(revision));
    }

    @Test
    void nullDraftFilesBehavesLikeOmittedLegacy() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challengeId = createChallengeAs(professor);
        String revision = revisionOf(challengeId);
        clearInvocations(provisioning);
        String operationId = startLegacy(challengeId, professor, "key-legacy-null", revision, true);

        mockMvc.perform(get(snapshotPath(challengeId, operationId)).headers(user(professor, "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.snapshot_sha256").isNotEmpty())
                .andExpect(jsonPath("$.files[0].path").isNotEmpty());
        verify(provisioning).professorTemplateFiles(eq(challengeId), eq(professor), eq(revision));
    }

    @Test
    void reorderedDraftFilesReplayTheSameOperation() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challengeId = createChallengeAs(professor);
        String revision = revisionOf(challengeId);
        String operationId = startDraft(challengeId, professor, "key-reordered", revision, contractDraftFiles());

        List<Map<String, String>> reversed = List.of(
                Map.of("path", "README.md", "content", "Draft only\n"),
                Map.of("path", CONTRACT_HIDDEN_PATH, "content", ""),
                Map.of("path", CONTRACT_MAIN_PATH, "content", CONTRACT_MAIN_CONTENT));
        mockMvc.perform(post(operationsPath(challengeId))
                        .headers(user(professor, "PROFESSOR"))
                        .header("Idempotency-Key", "key-reordered")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(draftBody("Add validation", revision, reversed)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.operation_id").value(operationId));
        assertThat(operationCount(challengeId)).isEqualTo(1);
    }

    @Test
    void differentDraftBytesWithTheSameKeyAreRejected() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challengeId = createChallengeAs(professor);
        String revision = revisionOf(challengeId);
        startDraft(challengeId, professor, "key-different-draft", revision, contractDraftFiles());

        List<Map<String, String>> changed = List.of(
                Map.of("path", "README.md", "content", "Changed\n"),
                Map.of("path", CONTRACT_MAIN_PATH, "content", CONTRACT_MAIN_CONTENT),
                Map.of("path", CONTRACT_HIDDEN_PATH, "content", ""));
        mockMvc.perform(post(operationsPath(challengeId))
                        .headers(user(professor, "PROFESSOR"))
                        .header("Idempotency-Key", "key-different-draft")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(draftBody("Add validation", revision, changed)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("idempotency_key_reused"));
        assertThat(operationCount(challengeId)).isEqualTo(1);
    }

    @Test
    void unsafeDraftPathIsRejectedBeforePersistence() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challengeId = createChallengeAs(professor);
        String revision = revisionOf(challengeId);
        String body = draftBody("Add validation", revision,
                List.of(Map.of("path", "../outside.txt", "content", "x")));

        mockMvc.perform(post(operationsPath(challengeId))
                        .headers(user(professor, "PROFESSOR"))
                        .header("Idempotency-Key", "key-unsafe-draft")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("invalid_authoring_request"));
        assertThat(operations.findByTeacherIdAndChallengeIdAndIdempotencyKey(professor, challengeId,
                "key-unsafe-draft")).isEmpty();
    }

    @Test
    void unavailableCoursePolicyDoesNotPersistADraftOperation() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challengeId = createChallengeAs(professor);
        String revision = revisionOf(challengeId);
        doThrow(new AuthoringException(HttpStatus.SERVICE_UNAVAILABLE,
                PracticalErrorCode.PRACTICAL_AUTHORING_POLICY_UNAVAILABLE, "The gate is unavailable"))
                .when(coursePolicy).requireAuthoringEnabled(anyString());
        clearInvocations(provisioning);

        mockMvc.perform(post(operationsPath(challengeId))
                        .headers(user(professor, "PROFESSOR"))
                        .header("Idempotency-Key", "key-draft-policy")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(draftBody("Add validation", revision, contractDraftFiles())))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("course_authoring_policy_unavailable"));
        assertThat(operations.findByTeacherIdAndChallengeIdAndIdempotencyKey(professor, challengeId,
                "key-draft-policy")).isEmpty();
        verify(provisioning, never()).professorTemplateFiles(any(), any(), any());
    }

    @Test
    void staleRevisionDoesNotPersistADraftOperation() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challengeId = createChallengeAs(professor);
        clearInvocations(provisioning);

        mockMvc.perform(post(operationsPath(challengeId))
                        .headers(user(professor, "PROFESSOR"))
                        .header("Idempotency-Key", "key-draft-stale")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(draftBody("Add validation", "stale-revision", contractDraftFiles())))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("stale_authoring_proposal"));
        assertThat(operations.findByTeacherIdAndChallengeIdAndIdempotencyKey(professor, challengeId,
                "key-draft-stale")).isEmpty();
        verify(provisioning, never()).professorTemplateFiles(any(), any(), any());
    }

    @Test
    void snapshotReadRejectsUnknownWrongChallengeAndForeignTeacher() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challengeId = createChallengeAs(professor);
        String revision = revisionOf(challengeId);
        String operationId = startDraft(challengeId, professor, "key-snapshot-owner", revision,
                contractDraftFiles());

        mockMvc.perform(get(snapshotPath(challengeId, operationId))
                        .headers(user(UUID.randomUUID().toString(), "PROFESSOR")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("PRACTICAL_ATTEMPT_NOT_OWNER"))
                .andExpect(jsonPath("$.files").doesNotExist());
        mockMvc.perform(get(snapshotPath(UUID.randomUUID().toString(), operationId))
                        .headers(user(professor, "PROFESSOR")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("authoring_operation_not_found"));
        mockMvc.perform(get(snapshotPath(challengeId, UUID.randomUUID().toString()))
                        .headers(user(professor, "PROFESSOR")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ROUTE_NOT_FOUND"));
    }

    @Test
    void expiredOperationSnapshotIsGoneButOwnershipStillComesFirst() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challengeId = createChallengeAs(professor);
        String revision = revisionOf(challengeId);
        String operationId = startDraft(challengeId, professor, "key-expired-draft", revision,
                contractDraftFiles());
        expireOperation(operationId);

        mockMvc.perform(get(snapshotPath(challengeId, operationId))
                        .headers(user(UUID.randomUUID().toString(), "PROFESSOR")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("PRACTICAL_ATTEMPT_NOT_OWNER"));
        mockMvc.perform(get(snapshotPath(challengeId, operationId)).headers(user(professor, "PROFESSOR")))
                .andExpect(status().isGone())
                .andExpect(jsonPath("$.code").value("authoring_operation_expired"))
                .andExpect(jsonPath("$.files").doesNotExist());
    }

    @Test
    void expiredOperationSnapshotSurvivesWhileItsPendingProposalIsLive() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challengeId = createChallengeAs(professor);
        String revision = revisionOf(challengeId);
        String operationId = startDraft(challengeId, professor, "key-live-pending", revision,
                contractDraftFiles());
        jdbc.update("update authoring_operations set status = 'READY', expires_at = ? where id = ?",
                Timestamp.from(Instant.now().minusSeconds(60)), operationId);
        seedPendingProposalFor(operationId, challengeId, professor, Instant.now().plusSeconds(86_400));

        mockMvc.perform(get(snapshotPath(challengeId, operationId)).headers(user(professor, "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.snapshot_sha256").value(CONTRACT_SNAPSHOT_SHA))
                .andExpect(jsonPath("$.files[0].path").value("README.md"))
                .andExpect(jsonPath("$.files[0].content").value("Draft only\n"));
    }

    @Test
    void expiredOperationSnapshotIsGoneWhenItsPendingProposalAlsoExpired() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challengeId = createChallengeAs(professor);
        String revision = revisionOf(challengeId);
        String operationId = startDraft(challengeId, professor, "key-expired-pending", revision,
                contractDraftFiles());
        jdbc.update("update authoring_operations set status = 'READY', expires_at = ? where id = ?",
                Timestamp.from(Instant.now().minusSeconds(60)), operationId);
        seedPendingProposalFor(operationId, challengeId, professor, Instant.now().minusSeconds(60));

        mockMvc.perform(get(snapshotPath(challengeId, operationId)).headers(user(professor, "PROFESSOR")))
                .andExpect(status().isGone())
                .andExpect(jsonPath("$.code").value("authoring_operation_expired"));
    }

    @Test
    void sameKeyAndPayloadReplaysAndDifferentPayloadIsRejected() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challengeId = createChallengeAs(professor);

        String operationId = start(challengeId, professor, "key-replay", "Add validation");
        mockMvc.perform(operationRequest(challengeId, professor, "key-replay", "Add validation"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.operation_id").value(operationId));

        mockMvc.perform(operationRequest(challengeId, professor, "key-replay", "Change something else"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("idempotency_key_reused"));
        assertThat(operations.findByTeacherIdAndChallengeIdAndIdempotencyKey(professor, challengeId,
                "key-replay")).isPresent();
    }

    @Test
    void secondActiveOperationIsRejected() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challengeId = createChallengeAs(professor);
        start(challengeId, professor, "key-active-1", "First instruction");

        mockMvc.perform(operationRequest(challengeId, professor, "key-active-2", "Second instruction"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("authoring_operation_active"));
    }

    @Test
    void simulatorConcurrentPostsRespectTheActiveLimit() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challengeId = createChallengeAs(professor);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<Integer> first = executor.submit(() -> statusOf(start, challengeId, professor, "key-race-1"));
            Future<Integer> second = executor.submit(() -> statusOf(start, challengeId, professor, "key-race-2"));
            start.countDown();
            List<Integer> statuses = List.of(first.get(15, TimeUnit.SECONDS), second.get(15, TimeUnit.SECONDS));
            assertThat(statuses).containsExactlyInAnyOrder(202, 409);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void foreignOperationIsForbidden() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challengeId = createChallengeAs(professor);
        String operationId = start(challengeId, professor, "key-owner", "Instruction");

        mockMvc.perform(get(operationPath(challengeId, operationId))
                        .headers(user(UUID.randomUUID().toString(), "PROFESSOR")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("PRACTICAL_ATTEMPT_NOT_OWNER"));
    }

    @Test
    void foreignProposalIsForbidden() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challengeId = createChallengeAs(professor);
        Seed seed = seedProposal(challengeId, professor, "Foreign proposal");

        mockMvc.perform(get(CHALLENGES + "/" + challengeId + "/authoring/proposals/" + seed.proposalId())
                        .headers(user(UUID.randomUUID().toString(), "PROFESSOR")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("PRACTICAL_ATTEMPT_NOT_OWNER"));
    }

    @Test
    void pendingProposalLimitBlocksANewOperation() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challengeId = createChallengeAs(professor);
        Seed seed = seedProposal(challengeId, professor, "Proposal instruction");
        jdbc.update("update authoring_operations set status = 'READY' where id = ?", seed.operationId());

        mockMvc.perform(operationRequest(challengeId, professor, "key-after-proposal", "Another instruction"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("authoring_proposal_pending"));
    }

    @Test
    void pendingProposalIsFoundWithoutALocalId() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challengeId = createChallengeAs(professor);
        Seed seed = seedProposal(challengeId, professor, "Pending recovery");

        mockMvc.perform(get(pendingPath(challengeId)).headers(user(professor, "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.proposal_id").value(seed.proposalId()))
                .andExpect(jsonPath("$.operation_id").value(seed.operationId()))
                .andExpect(jsonPath("$.challenge_id").value(challengeId))
                .andExpect(jsonPath("$.status").value("PENDING_REVIEW"))
                .andExpect(jsonPath("$.summary").value("Proposal summary"))
                .andExpect(jsonPath("$.operations[0].operation").value("MODIFY"))
                .andExpect(jsonPath("$.operations[0].path").value(MODIFIED_PATH))
                .andExpect(jsonPath("$.operations[0].before_sha256").value("before-sha"))
                .andExpect(jsonPath("$.operations[0].after_content").value("class Main {}"))
                .andExpect(jsonPath("$.operations[0].afterContent").doesNotExist());
    }

    @Test
    void pendingProposalIsAnEmptyAnswerWhenThereIsNone() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challengeId = createChallengeAs(professor);

        mockMvc.perform(get(pendingPath(challengeId)).headers(user(professor, "PROFESSOR")))
                .andExpect(status().isNoContent())
                .andExpect(content().string(""));
    }

    @Test
    void expiredPendingProposalIsNotReturnedAndIsMarkedExpired() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challengeId = createChallengeAs(professor);
        Seed seed = seedProposal(challengeId, professor, "Expired recovery");
        jdbc.update("update authoring_proposals set expires_at = ? where id = ?",
                Timestamp.from(Instant.now().minusSeconds(60)), seed.proposalId());

        mockMvc.perform(get(pendingPath(challengeId)).headers(user(professor, "PROFESSOR")))
                .andExpect(status().isNoContent());
        assertThat(proposals.findById(seed.proposalId()).orElseThrow().getStatus())
                .isEqualTo(AuthoringProposalStatus.EXPIRED);
    }

    @Test
    void decidedProposalIsNotReturnedAsPending() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challengeId = createChallengeAs(professor);
        Seed seed = seedProposal(challengeId, professor, "Decided recovery");

        mockMvc.perform(decision(challengeId, seed.proposalId(), professor, "REJECT", "[]"))
                .andExpect(status().isOk());

        mockMvc.perform(get(pendingPath(challengeId)).headers(user(professor, "PROFESSOR")))
                .andExpect(status().isNoContent());
    }

    @Test
    void foreignProfessorCannotDiscoverAnotherPendingProposal() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challengeId = createChallengeAs(professor);
        seedProposal(challengeId, professor, "Private pending");

        mockMvc.perform(get(pendingPath(challengeId))
                        .headers(user(UUID.randomUUID().toString(), "PROFESSOR")))
                .andExpect(status().isNoContent());
    }

    @Test
    void userWithoutTeachingRoleGetsNotFoundForPendingDiscovery() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challengeId = createChallengeAs(professor);
        String outsider = UUID.randomUUID().toString();
        when(teachingMemberships.teachingMembershipOf(COHORT_ID, outsider)).thenReturn(Optional.empty());

        mockMvc.perform(get(pendingPath(challengeId)).headers(user(outsider, "PROFESSOR")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ROUTE_NOT_FOUND"));
    }

    @Test
    void readOnlyTeacherCannotUseCopilotBecauseItNeedsEditAccess() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challengeId = createChallengeAs(professor);
        String readOnly = UUID.randomUUID().toString();
        when(teachingMemberships.teachingMembershipOf(COHORT_ID, readOnly)).thenReturn(Optional.of(
                new TeachingMembership(COHORT_ID, readOnly, TeachingRole.PROFESSOR_READ_ONLY)));

        mockMvc.perform(get(pendingPath(challengeId)).headers(user(readOnly, "PROFESSOR")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("PRACTICAL_CHALLENGE_EDIT_FORBIDDEN"));
        mockMvc.perform(operationRequest(challengeId, readOnly, "key-read-only", "Add validation"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("PRACTICAL_CHALLENGE_EDIT_FORBIDDEN"));
    }

    @Test
    void pendingDiscoveryOfAnUnknownChallengeIsNotFound() throws Exception {
        mockMvc.perform(get(pendingPath(UUID.randomUUID().toString()))
                        .headers(user(UUID.randomUUID().toString(), "PROFESSOR")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ROUTE_NOT_FOUND"));
    }

    @Test
    void pendingDiscoveryRequiresAnAuthenticatedProfessor() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challengeId = createChallengeAs(professor);

        mockMvc.perform(get(pendingPath(challengeId)))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get(pendingPath(challengeId))
                        .headers(user(UUID.randomUUID().toString(), "STUDENT")))
                .andExpect(status().isForbidden());
    }

    @Test
    void foreignTeacherRowIsExcludedFromTheOwnersPendingSelection() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challengeId = createChallengeAs(professor);
        Seed own = seedProposal(challengeId, professor, "Owner pending");
        AuthoringProposalEntity stored = proposals.findById(own.proposalId()).orElseThrow();
        proposals.save(copyOf(stored, UUID.randomUUID().toString(), challengeId, "ffffffff-ffff-4fff-8fff-ffffffffffff",
                Instant.now().plusSeconds(3600)));

        mockMvc.perform(get(pendingPath(challengeId)).headers(user(professor, "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.proposal_id").value(own.proposalId()));
    }

    @Test
    void pendingSelectionIsScopedToTheRequestedChallenge() throws Exception {
        String professor = UUID.randomUUID().toString();
        String firstChallenge = createChallengeAs(professor);
        Seed first = seedProposal(firstChallenge, professor, "First challenge pending");
        String secondChallenge = createChallengeAs(professor);

        mockMvc.perform(get(pendingPath(secondChallenge)).headers(user(professor, "PROFESSOR")))
                .andExpect(status().isNoContent());
        mockMvc.perform(get(pendingPath(firstChallenge)).headers(user(professor, "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.proposal_id").value(first.proposalId()));
    }

    @Test
    void staleProposalIsNotReturnedAsPending() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challengeId = createChallengeAs(professor);
        Seed seed = seedProposal(challengeId, professor, "Stale recovery");
        jdbc.update("update authoring_proposals set status = 'STALE' where id = ?", seed.proposalId());

        mockMvc.perform(get(pendingPath(challengeId)).headers(user(professor, "PROFESSOR")))
                .andExpect(status().isNoContent());
    }

    @Test
    void equalCreationInstantsAreBrokenByIdDescending() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challengeId = createChallengeAs(professor);
        Seed template = seedProposal(challengeId, professor, "Tie template");
        AuthoringProposalEntity stored = proposals.findById(template.proposalId()).orElseThrow();
        Instant sameInstant = Instant.now().plusSeconds(60);
        proposals.save(copyOf(stored, challengeId, "7e570000-0000-4000-8000-000000000001", sameInstant));
        proposals.save(copyOf(stored, challengeId, "ffffffff-ffff-4fff-8fff-ffffffffffff", sameInstant));
        jdbc.update("update authoring_proposals set status = 'ACCEPTED' where id = ?", template.proposalId());

        mockMvc.perform(get(pendingPath(challengeId)).headers(user(professor, "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.proposal_id").value("ffffffff-ffff-4fff-8fff-ffffffffffff"));
    }

    @Test
    void newestPendingProposalIsSelectedDeterministically() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challengeId = createChallengeAs(professor);
        Seed older = seedProposal(challengeId, professor, "Older pending");
        jdbc.update("update authoring_proposals set status = 'ACCEPTED' where id = ?", older.proposalId());
        Seed newer = seedProposal(challengeId, professor, "Newer pending");
        jdbc.update("update authoring_proposals set status = 'PENDING_REVIEW', created_at = ? where id = ?",
                Timestamp.from(Instant.now().minusSeconds(120)), older.proposalId());

        mockMvc.perform(get(pendingPath(challengeId)).headers(user(professor, "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.proposal_id").value(newer.proposalId()));
    }

    @Test
    void changedChallengeVersionMarksProposalStaleWithoutGit() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challengeId = createChallengeAs(professor);
        Seed seed = seedProposal(challengeId, professor, "Stale instruction");

        PracticalChallengeEntity challenge = challenges.findById(challengeId).orElseThrow();
        challenge.recordVersionCommitSha("f".repeat(40));
        challenges.save(challenge);

        mockMvc.perform(decision(challengeId, seed.proposalId(), professor, "ACCEPT", "[\"" + MODIFIED_PATH + "\"]"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("stale_authoring_proposal"));
        assertThat(proposals.findById(seed.proposalId()).orElseThrow().getStatus())
                .isEqualTo(AuthoringProposalStatus.STALE);
        verify(workspaceService, never()).syncTemplate(any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void acceptReturnsSelectedChangesWithoutGitOrFileWrites() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challengeId = createChallengeAs(professor);
        Seed seed = seedProposal(challengeId, professor, "Accept instruction");
        String before = templateFiles(challengeId, professor);

        mockMvc.perform(decision(challengeId, seed.proposalId(), professor, "ACCEPT",
                        "[\"" + MODIFIED_PATH + "\"]"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACCEPTED"))
                .andExpect(jsonPath("$.operations[0].operation").value("MODIFY"))
                .andExpect(jsonPath("$.operations[0].path").value(MODIFIED_PATH))
                .andExpect(jsonPath("$.operations[0].after_content").value("class Main {}"));

        assertThat(templateFiles(challengeId, professor)).isEqualTo(before);
        verify(workspaceService, never()).syncTemplate(any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void acceptRequiresAnExplicitNonEmptySelection() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challengeId = createChallengeAs(professor);
        Seed seed = seedProposal(challengeId, professor, "Explicit selection");

        mockMvc.perform(decision(challengeId, seed.proposalId(), professor, "ACCEPT", "[]"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("invalid_authoring_request"));
    }

    @Test
    void rejectWithAcceptedPathsIsRejected() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challengeId = createChallengeAs(professor);
        Seed seed = seedProposal(challengeId, professor, "Reject selection");

        mockMvc.perform(decision(challengeId, seed.proposalId(), professor, "REJECT",
                        "[\"" + MODIFIED_PATH + "\"]"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("invalid_authoring_request"));
    }

    @Test
    void rejectStillRecordsWhenTheChallengeChanged() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challengeId = createChallengeAs(professor);
        Seed seed = seedProposal(challengeId, professor, "Reject stale");
        PracticalChallengeEntity challenge = challenges.findById(challengeId).orElseThrow();
        challenge.recordVersionCommitSha("f".repeat(40));
        challenges.save(challenge);

        mockMvc.perform(decision(challengeId, seed.proposalId(), professor, "REJECT", "[]"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REJECTED"));
        verify(workspaceService, never()).syncTemplate(any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void rejectRecordsTheDecisionWithoutTouchingTheWorkspace() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challengeId = createChallengeAs(professor);
        Seed seed = seedProposal(challengeId, professor, "Reject instruction");
        String before = templateFiles(challengeId, professor);

        mockMvc.perform(decision(challengeId, seed.proposalId(), professor, "REJECT", "[]"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REJECTED"))
                .andExpect(jsonPath("$.operations").isEmpty());

        assertThat(templateFiles(challengeId, professor)).isEqualTo(before);
        verify(workspaceService, never()).syncTemplate(any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void unavailableCoursePolicyDoesNotPersistAnOperation() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challengeId = createChallengeAs(professor);
        doThrow(new AuthoringException(HttpStatus.SERVICE_UNAVAILABLE,
                PracticalErrorCode.PRACTICAL_AUTHORING_POLICY_UNAVAILABLE, "The gate is unavailable"))
                .when(coursePolicy).requireAuthoringEnabled(anyString());

        mockMvc.perform(operationRequest(challengeId, professor, "key-policy", "Instruction"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("course_authoring_policy_unavailable"));
        assertThat(operations.findByTeacherIdAndChallengeIdAndIdempotencyKey(professor, challengeId,
                "key-policy")).isEmpty();
    }

    private String startDraft(String challengeId, String professor, String key, String revision,
            List<Map<String, String>> files) throws Exception {
        return startOperation(challengeId, professor, key, draftBody("Add validation", revision, files));
    }

    private String startLegacy(String challengeId, String professor, String key, String revision,
            boolean nullDraft) throws Exception {
        return startOperation(challengeId, professor, key,
                nullDraft ? nullDraftBody("Add validation", revision) : legacyBody("Add validation", revision));
    }

    private String startOperation(String challengeId, String professor, String key, String body) throws Exception {
        String response = mockMvc.perform(post(operationsPath(challengeId))
                        .headers(user(professor, "PROFESSOR"))
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isAccepted())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(response, "$.operation_id");
    }

    private static String draftBody(String instruction, String revision, List<Map<String, String>> files) {
        ObjectNode body = baseBody(instruction, revision);
        ArrayNode array = body.putArray("draft_files");
        for (Map<String, String> file : files) {
            array.addObject().put("path", file.get("path")).put("content", file.get("content"));
        }
        return body.toString();
    }

    private static String nullDraftBody(String instruction, String revision) {
        return baseBody(instruction, revision).putNull("draft_files").toString();
    }

    private static String legacyBody(String instruction, String revision) {
        return baseBody(instruction, revision).toString();
    }

    private static ObjectNode baseBody(String instruction, String revision) {
        ObjectNode body = JSON.createObjectNode();
        body.put("instruction", instruction);
        body.put("base_revision", revision);
        return body;
    }

    private static List<Map<String, String>> contractDraftFiles() {
        return List.of(
                Map.of("path", CONTRACT_MAIN_PATH, "content", CONTRACT_MAIN_CONTENT),
                Map.of("path", CONTRACT_HIDDEN_PATH, "content", ""),
                Map.of("path", "README.md", "content", "Draft only\n"));
    }

    private String revisionOf(String challengeId) {
        return challenges.findById(challengeId).orElseThrow().getVersionCommitSha();
    }

    private long operationCount(String challengeId) {
        Long count = jdbc.queryForObject(
                "select count(*) from authoring_operations where challenge_id = ?", Long.class, challengeId);
        return count == null ? 0 : count;
    }

    private void expireOperation(String operationId) {
        jdbc.update("update authoring_operations set expires_at = ? where id = ?",
                Timestamp.from(Instant.now().minusSeconds(60)), operationId);
    }

    private void seedPendingProposalFor(String operationId, String challengeId, String professor,
            Instant expiresAt) {
        AuthoringOperationEntity operation = operations.findById(operationId).orElseThrow();
        Instant now = Instant.now();
        ChangeSet changeSet = new ChangeSet(1, "remote-request", operation.getCourseCohortId(), challengeId,
                operation.getBaseRevision(), operation.getSnapshotSha256(), "Proposal summary",
                List.of(new ChangeSetOperation(ChangeSetOperation.Operation.MODIFY, "README.md",
                        CONTRACT_README_SHA, "Changed\n")));
        String json = AuthoringWireJson.changeSetJson(changeSet);
        proposals.save(AuthoringProposalEntity.builder()
                .id(UUID.randomUUID().toString())
                .operationId(operationId)
                .challengeId(challengeId)
                .teacherId(professor)
                .baseRevision(operation.getBaseRevision())
                .snapshotSha256(operation.getSnapshotSha256())
                .changeSet(json)
                .contentSha256(AuthoringWireJson.sha256(json))
                .status(AuthoringProposalStatus.PENDING_REVIEW)
                .createdAt(now)
                .updatedAt(now)
                .expiresAt(expiresAt)
                .build());
    }

    private static String operationsPath(String challengeId) {
        return CHALLENGES + "/" + challengeId + "/authoring/operations";
    }

    private static String snapshotPath(String challengeId, String operationId) {
        return operationPath(challengeId, operationId) + "/snapshot";
    }

    private int statusOf(CountDownLatch start, String challengeId, String professor, String key) throws Exception {
        start.await(5, TimeUnit.SECONDS);
        return mockMvc.perform(operationRequest(challengeId, professor, key, "Instruction " + key))
                .andReturn().getResponse().getStatus();
    }

    private String start(String challengeId, String professor, String key, String instruction) throws Exception {
        String body = mockMvc.perform(operationRequest(challengeId, professor, key, instruction))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("PENDING_DISPATCH"))
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.operation_id");
    }

    private AuthoringProposalEntity copyOf(AuthoringProposalEntity source, String teacherId, String challengeId,
            String id, Instant createdAt) {
        return AuthoringProposalEntity.builder()
                .id(id)
                .operationId(UUID.randomUUID().toString())
                .challengeId(challengeId)
                .teacherId(teacherId)
                .baseRevision(source.getBaseRevision())
                .snapshotSha256(source.getSnapshotSha256())
                .changeSet(source.getChangeSet())
                .contentSha256(source.getContentSha256())
                .status(AuthoringProposalStatus.PENDING_REVIEW)
                .createdAt(createdAt)
                .updatedAt(createdAt)
                .expiresAt(createdAt.plusSeconds(86_400))
                .build();
    }

    private AuthoringProposalEntity copyOf(AuthoringProposalEntity source, String challengeId, String id,
            Instant createdAt) {
        return copyOf(source, source.getTeacherId(), challengeId, id, createdAt);
    }

    private Seed seedProposal(String challengeId, String professor, String instruction) throws Exception {
        String operationId = start(challengeId, professor, "key-" + UUID.randomUUID(), instruction);
        AuthoringOperationEntity operation = operations.findById(operationId).orElseThrow();
        jdbc.update("update authoring_operations set status = 'READY' where id = ?", operationId);
        Instant now = Instant.now();
        ChangeSet changeSet = new ChangeSet(1, "remote-request", operation.getCourseCohortId(), challengeId,
                operation.getBaseRevision(), operation.getSnapshotSha256(), "Proposal summary",
                List.of(new ChangeSetOperation(ChangeSetOperation.Operation.MODIFY, MODIFIED_PATH, "before-sha",
                        "class Main {}")));
        String json = AuthoringWireJson.changeSetJson(changeSet);
        AuthoringProposalEntity proposal = AuthoringProposalEntity.builder()
                .id(UUID.randomUUID().toString())
                .operationId(operationId)
                .challengeId(challengeId)
                .teacherId(professor)
                .baseRevision(operation.getBaseRevision())
                .snapshotSha256(operation.getSnapshotSha256())
                .changeSet(json)
                .contentSha256(AuthoringWireJson.sha256(json))
                .status(AuthoringProposalStatus.PENDING_REVIEW)
                .createdAt(now)
                .updatedAt(now)
                .expiresAt(now.plusSeconds(86_400))
                .build();
        proposals.save(proposal);
        return new Seed(operationId, proposal.getId());
    }

    private String createChallengeAs(String professorId) throws Exception {
        String challengeId = UUID.randomUUID().toString();
        mockMvc.perform(post(CHALLENGES)
                        .headers(user(professorId, "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"challenge_id\":\"" + challengeId + "\",\"title\":\"Add two numbers\","
                                + "\"statement\":\"Read two numbers and print their sum.\","
                                + "\"difficulty\":\"BASIC\",\"type\":\"ALGORITHMS_WITH_AUTOMATIC_TESTS\","
                                + "\"language\":\"JAVA\",\"course_id\":\"" + COURSE_ID + "\","
                                + "\"course_cohort_id\":\"" + COHORT_ID + "\"}"))
                .andExpect(status().isCreated());
        ProvisionedChallenges.awaitReady(mockMvc, challengeId);
        return challengeId;
    }

    private String templateFiles(String challengeId, String professor) throws Exception {
        return mockMvc.perform(get(CHALLENGES + "/" + challengeId + "/template/files")
                        .headers(user(professor, "PROFESSOR")))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    private MockHttpServletRequestBuilder operationRequest(String challengeId, String professor, String key,
            String instruction) {
        return post(CHALLENGES + "/" + challengeId + "/authoring/operations")
                .headers(user(professor, "PROFESSOR"))
                .header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"instruction\":\"" + instruction + "\"}");
    }

    private MockHttpServletRequestBuilder decision(String challengeId, String proposalId, String professor,
            String decision, String acceptedPaths) {
        return post(CHALLENGES + "/" + challengeId + "/authoring/proposals/" + proposalId + "/decision")
                .headers(user(professor, "PROFESSOR"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"decision\":\"" + decision + "\",\"accepted_paths\":" + acceptedPaths + "}");
    }

    private static String pendingPath(String challengeId) {
        return CHALLENGES + "/" + challengeId + "/authoring/proposals/pending";
    }

    private static String operationPath(String challengeId, String operationId) {
        return CHALLENGES + "/" + challengeId + "/authoring/operations/" + operationId;
    }

    private static HttpHeaders user(String userId, String roles) {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "user");
        headers.add(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001");
        headers.add(IdentityHeaders.USER_ID, userId);
        headers.add(IdentityHeaders.USER_ROLES, roles);
        return headers;
    }

    private record Seed(String operationId, String proposalId) {
    }
}
