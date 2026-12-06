package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort;
import ar.edu.utn.frc.tup.p4.dtos.AttemptCreateRequest;
import ar.edu.utn.frc.tup.p4.dtos.ReferenceSolutionRequest;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.AttemptTemplateBindingJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.services.AttemptService;
import ar.edu.utn.frc.tup.p4.services.AttemptTemplateBindingService;
import ar.edu.utn.frc.tup.p4.services.ReferenceSolutionService;
import ar.edu.utn.frc.tup.p4.support.TestRequestIdentity;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import ar.edu.utn.frc.tup.p4.workspace.application.port.BaseTemplateResolver;
import ar.edu.utn.frc.tup.p4.workspace.application.port.ResolvedBaseTemplate;
import ar.edu.utn.frc.tup.p4.workspace.domain.VerifiedTemplateSnapshot;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ChallengeTemplateNotReadyException;
import ar.edu.utn.frc.tup.p4.exceptions.AttemptContextChangedException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.RepositoryConflictException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Real persistence and transaction tests, with a test-only Git provider. */
@org.springframework.test.context.TestPropertySource(properties = "app.attempts.provisioning.max-attempts=1")
class AttemptTemplateBindingIntegrationTest extends ReferenceSolutionIntegrationTest {
    @Autowired private AttemptService attempts;
    @Autowired private ReferenceSolutionService references;
    @Autowired private AttemptTemplateBindingService bindingService;
    @Autowired private AttemptJpaRepository attemptRows;
    @Autowired private PracticalChallengeJpaRepository challenges;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private MockMvc mvc;
    @MockitoSpyBean private WorkspaceService workspaces;
    @MockitoSpyBean private AttemptTemplateBindingJpaRepository bindings;
    @MockitoSpyBean private BaseTemplateResolver baseTemplates;
    @MockitoBean private TeachingMembershipPort teachingMembership;

    @ParameterizedTest
    @EnumSource(value = ChallengeType.class, names = "ALGORITHMS_WITH_AUTOMATIC_TESTS")
    void bindsEveryModalityWithoutMakingTeacherReferencesMandatory(ChallengeType modality) throws Exception {
        String challenge = createChallenge(UUID.randomUUID().toString(), modality);
        String attemptId = UUID.randomUUID().toString();
        var response = attempts.start(request(attemptId, challenge), "motor");
        var binding = bindings.findById(attemptId).orElseThrow();
        assertThat(binding.getSanitizedTemplateCommitSha()).isEqualTo(binding.getTemplateCommitSha());
        assertThat(binding.getReferenceRevisionId()).isNull();
        assertThat(binding.getTypeRuleVersion()).isNull();
        assertThat(attempts.findById(attemptId, "motor", false, true).getMandatoryCondition()).isNull();
        assertThat(binding.getTemplateCommitSha()).isEqualTo(response.getVersionCommitSha());
        assertThat(binding.getStatementHash()).hasSize(64);
        assertThat(binding.getTreeSha()).isNotBlank();
        assertThat(attemptRows.findById(attemptId).orElseThrow().getHeadSha())
                .isEqualTo(binding.getWorkspaceCommitSha());
        assertThat(response.getRequestedTemplateCommitSha()).isEqualTo("caller-untrusted-sha");
    }

    @Test
    void keepsTheBoundRevisionAndVersionAfterTeacherChanges() throws Exception {
        String teacher = UUID.randomUUID().toString();
        String challenge = createChallenge(teacher);
        certifyTemplate(challenge);
        var initial = references.get(challenge, teacher);
        var first = references.confirm(challenge, teacher, new ReferenceSolutionRequest("private-binding-marker",
                null, initial.templateCommitSha(), initial.statementHash()));
        String attemptId = UUID.randomUUID().toString();
        attempts.start(request(attemptId, challenge), "motor");
        String publicDetail = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .get("/api/practical-challenge/attempts/" + attemptId)
                .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, "10000000-0000-4000-8000-000000000010").header(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001").header(IdentityHeaders.USER_ROLES, "STUDENT"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(publicDetail).doesNotContain("private-binding-marker", first.revision().revisionId().toString(),
                "reference_revision_id", "statement_hash", "tree_sha");
        references.confirm(challenge, teacher, new ReferenceSolutionRequest("new-private-marker",
                first.revision().revisionId(), first.templateCommitSha(), first.statementHash()));
        jdbc.update("update practical_challenges set version_commit_sha = ?, statement = ? "
                + "where practical_challenge_id = ?", "later-version", "later statement", challenge);

        var binding = bindings.findById(attemptId).orElseThrow();
        assertThat(binding.getReferenceRevisionId()).isEqualTo(first.revision().revisionId());
        assertThat(binding.getStatementHash()).isEqualTo(first.statementHash());
        String courseCohortId = attemptRows.findById(attemptId).orElseThrow().getCourseCohortId();
        when(teachingMembership.teachingMembershipOf(eq(courseCohortId), eq(teacher))).thenReturn(
                Optional.of(new TeachingMembershipPort.TeachingMembership(courseCohortId, teacher,
                        TeachingMembershipPort.TeachingRole.PROFESSOR)));
        String teacherDetail = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .get("/api/practical-challenge/attempts/" + attemptId)
                .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, teacher).header(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001").header(IdentityHeaders.USER_ROLES, "PROFESSOR"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(teacherDetail).contains(first.templateCommitSha()).doesNotContain("private-binding-marker",
                "new-private-marker", first.revision().revisionId().toString(), "later-version");
        assertThat(attempts.provisioningStatus(attemptId).getVersionCommitSha()).isEqualTo(first.templateCommitSha());
        try (var identity = TestRequestIdentity.user(teacher, "PROFESSOR",
                UUID.fromString("7e570000-0000-4000-8000-000000000001"))) {
            assertThat(attempts.findAll(teacher, false, false).stream()
                    .filter(value -> value.getId().equals(attemptId)).findFirst()
                    .orElseThrow().getVersionCommitSha()).isEqualTo(first.templateCommitSha());
        }
    }

    @Test
    void incompatibleReferencesRemainUnboundAndAreNotAttachedLater() throws Exception {
        String teacher = UUID.randomUUID().toString();
        String challenge = createChallenge(teacher);
        certifyTemplate(challenge);
        var initial = references.get(challenge, teacher);
        var old = references.confirm(challenge, teacher, new ReferenceSolutionRequest("old private reference", null,
                initial.templateCommitSha(), initial.statementHash()));
        jdbc.update("update practical_challenges set statement = ? where practical_challenge_id = ?",
                "revised statement", challenge);
        String attemptId = UUID.randomUUID().toString();
        attempts.start(request(attemptId, challenge), "motor");
        var current = references.get(challenge, teacher);
        references.confirm(challenge, teacher, new ReferenceSolutionRequest("compatible new reference",
                old.revision().revisionId(), current.templateCommitSha(), current.statementHash()));
        assertThat(bindings.findById(attemptId).orElseThrow().getReferenceRevisionId()).isNull();
    }

    @Test
    void verificationFailureLeavesNoAttemptOrBinding() throws Exception {
        String challenge = createChallenge(UUID.randomUUID().toString());
        certifyTemplate(challenge);
        String attemptId = UUID.randomUUID().toString();
        doThrow(new ChallengeTemplateNotReadyException("Template mismatch")).when(workspaces)
                .verifyTemplateSnapshot(any(), any(), any(), any(), any());
        assertThatThrownBy(() -> attempts.start(request(attemptId, challenge), "motor"))
                .isInstanceOf(ChallengeTemplateNotReadyException.class);
        assertAbsent(attemptId);
    }

    @ParameterizedTest
    @ValueSource(strings = {"unexpected", "missing", "blank-head", "blank-tree"})
    void providerCannotBindInvalidVerificationFacts(String kind) throws Exception {
        String challenge = createChallenge(UUID.randomUUID().toString());
        certifyTemplate(challenge);
        String attemptId = UUID.randomUUID().toString();
        String expected = challenges.findById(challenge).orElseThrow().getVersionCommitSha();
        VerifiedTemplateSnapshot snapshot = switch (kind) {
            case "missing" -> null;
            case "blank-head" -> new VerifiedTemplateSnapshot(expected, "", "tree");
            case "blank-tree" -> new VerifiedTemplateSnapshot(expected, "workspace", "");
            default -> new VerifiedTemplateSnapshot("wrong-template", "workspace", "tree");
        };
        doReturn(snapshot).when(workspaces)
                .verifyTemplateSnapshot(any(), any(), any(), any(), any());
        assertThatThrownBy(() -> attempts.start(request(attemptId, challenge), "motor"))
                .isInstanceOf(ChallengeTemplateNotReadyException.class);
        assertAbsent(attemptId);
    }

    @Test
    void missingTemplateVersionCannotCreateAnAttempt() throws Exception {
        String challenge = createChallenge(UUID.randomUUID().toString());
        String attemptId = UUID.randomUUID().toString();
        jdbc.update("update practical_challenges set version_commit_sha = '' where practical_challenge_id = ?",
                challenge);
        assertThatThrownBy(() -> attempts.start(request(attemptId, challenge), "motor"))
                .isInstanceOf(ChallengeTemplateNotReadyException.class);
        assertAbsent(attemptId);
    }

    @Test
    void uncertifiedTemplateVersionCannotCreateAnAttempt() throws Exception {
        String challenge = createChallenge(UUID.randomUUID().toString());
        String attemptId = UUID.randomUUID().toString();
        jdbc.update("update practical_challenges set sanitized_template_commit_sha = null "
                + "where practical_challenge_id = ?", challenge);

        // The attempt first tries to certify on demand; when that readback fails the version stays uncertified.
        doReturn(false).when(workspaces).certifyCurrentVersionOnDemand(challenge);

        assertThatThrownBy(() -> attempts.start(request(attemptId, challenge), "motor"))
                .isInstanceOf(ChallengeTemplateNotReadyException.class);
        assertAbsent(attemptId);
    }

    @Test
    void statementOnlyVersionUpdateInvalidatesThePersistedCertificate() throws Exception {
        String challenge = createChallenge(UUID.randomUUID().toString());
        String attemptId = UUID.randomUUID().toString();
        certifyTemplate(challenge);
        jdbc.update("update practical_challenges set version_commit_sha = ? where practical_challenge_id = ?",
                "abcdef0123456789abcdef0123456789abcdef01", challenge);

        assertThatThrownBy(() -> attempts.start(request(attemptId, challenge), "motor"))
                .isInstanceOf(ChallengeTemplateNotReadyException.class);
        assertAbsent(attemptId);
    }

    @Test
    void resolvedTemplateMustMatchTheSanitizedCertificate() throws Exception {
        String challenge = createChallenge(UUID.randomUUID().toString());
        String attemptId = UUID.randomUUID().toString();
        certifyTemplate(challenge);
        jdbc.update("update practical_challenges set version_commit_sha = ? where practical_challenge_id = ?",
                "abcdef0123456789abcdef0123456789abcdef01", challenge);

        assertThatThrownBy(() -> attempts.start(request(attemptId, challenge), "motor"))
                .isInstanceOf(ChallengeTemplateNotReadyException.class);
        assertAbsent(attemptId);
    }

    @Test
    void resolverCannotReplaceCertifiedChallengeShaWithAnotherCommit() throws Exception {
        String challenge = createChallenge(UUID.randomUUID().toString());
        certifyTemplate(challenge);
        String certifiedSha = challenges.findById(challenge).orElseThrow().getVersionCommitSha();
        String challengeRepository = challenges.findById(challenge).orElseThrow().getRepositoryUrl();
        assertThat(challenges.findById(challenge).orElseThrow().getSanitizedTemplateCommitSha())
                .isEqualTo(certifiedSha);
        String attemptId = UUID.randomUUID().toString();
        doReturn(new ResolvedBaseTemplate(challengeRepository, "different-resolved-sha"))
                .when(baseTemplates).resolve(any(), any(), any(), any(), any());
        doReturn(new VerifiedTemplateSnapshot("different-resolved-sha", "workspace-head", "workspace-tree"))
                .when(workspaces).verifyTemplateSnapshot(any(), any(), any(), any(), any());

        assertThatThrownBy(() -> attempts.start(request(attemptId, challenge), "motor"))
                .isInstanceOf(ChallengeTemplateNotReadyException.class);

        verify(baseTemplates, org.mockito.Mockito.atLeastOnce()).resolve(eq(challengeRepository), eq(certifiedSha), any(), any(), any());
        assertThat(challenges.findById(challenge).orElseThrow().getVersionCommitSha()).isEqualTo(certifiedSha);
        assertThat(challenges.findById(challenge).orElseThrow().getRepositoryUrl()).isEqualTo(challengeRepository);
        assertAbsent(attemptId);
    }

    @ParameterizedTest
    @ValueSource(strings = {"statement", "version_commit_sha", "repository_url", "course_id"})
    void concurrentChallengeChangeRejectsThePreparedAttempt(String column) throws Exception {
        String challenge = createChallenge(UUID.randomUUID().toString());
        certifyTemplate(challenge);
        String attemptId = UUID.randomUUID().toString();
        doAnswer(invocation -> {
            Object verified = invocation.callRealMethod();
            jdbc.update("update practical_challenges set " + column + " = ? where practical_challenge_id = ?",
                    "changed during provisioning", challenge);
            return verified;
        }).when(workspaces).verifyTemplateSnapshot(any(), any(), any(), any(), any());
        assertThatThrownBy(() -> attempts.start(request(attemptId, challenge), "motor"))
                .isInstanceOf(AttemptContextChangedException.class);
        assertAbsent(attemptId);
    }

    @Test
    void concurrentReferenceConfirmationRejectsThePreparedAttempt() throws Exception {
        String teacher = UUID.randomUUID().toString();
        String challenge = createChallenge(teacher);
        certifyTemplate(challenge);
        String attemptId = UUID.randomUUID().toString();
        doAnswer(invocation -> {
            Object verified = invocation.callRealMethod();
            var initial = references.get(challenge, teacher);
            references.confirm(challenge, teacher, new ReferenceSolutionRequest("confirmed during provisioning", null,
                    initial.templateCommitSha(), initial.statementHash()));
            return verified;
        }).when(workspaces).verifyTemplateSnapshot(any(), any(), any(), any(), any());
        assertThatThrownBy(() -> attempts.start(request(attemptId, challenge), "motor"))
                .isInstanceOf(AttemptContextChangedException.class);
        assertAbsent(attemptId);
    }

    @Test
    void bindingStorageFailureFailsTheProvisioningAndNeverMarksTheAttemptReady() throws Exception {
        String challenge = createChallenge(UUID.randomUUID().toString());
        certifyTemplate(challenge);
        String attemptId = UUID.randomUUID().toString();
        doThrow(new DataIntegrityViolationException("Injected storage failure")).when(bindings).saveAndFlush(any());
        assertThatThrownBy(() -> attempts.start(request(attemptId, challenge), "motor"))
                .isInstanceOf(IllegalStateException.class);
        assertAbsent(attemptId);
    }

    @Test
    void legacyAttemptsAreNotBackfilledByReads() throws Exception {
        String challenge = createChallenge(UUID.randomUUID().toString());
        String attemptId = UUID.randomUUID().toString();
        AttemptEntity legacy = attemptRows.saveAndFlush(AttemptEntity.builder().id(attemptId)
                .practicalChallenge(challenges.findById(challenge).orElseThrow()).repositoryUrl("legacy://workspace")
                .creationDatetime(Instant.now()).build());
        assertThat(bindingService.templateVersion(legacy)).isEqualTo(legacy.getPracticalChallenge().getVersionCommitSha());
        assertThat(bindingService.templateRepository(legacy)).isEqualTo(legacy.getPracticalChallenge().getRepositoryUrl());
        assertThat(bindings.findById(attemptId)).isEmpty();
    }

    @Test
    void concurrentDuplicateCreationKeepsOnlyOneAttemptAndBinding() throws Exception {
        String challenge = createChallenge(UUID.randomUUID().toString());
        certifyTemplate(challenge);
        String attemptId = UUID.randomUUID().toString();
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> createOutcome(attemptId, challenge));
            var second = executor.submit(() -> createOutcome(attemptId, challenge));
            assertThat(java.util.List.of(first.get(20, TimeUnit.SECONDS), second.get(20, TimeUnit.SECONDS)))
                    .containsExactly("CREATED", "CREATED");
        }
        assertThat(attemptRows.existsById(attemptId)).isTrue();
        assertThat(bindings.findById(attemptId)).isPresent();
    }

    private String createOutcome(String attemptId, String challenge) {
        try {
            attempts.start(request(attemptId, challenge), "motor");
            return "CREATED";
        } catch (RepositoryConflictException | AttemptContextChangedException conflict) {
            return "CONFLICT";
        }
    }

    private AttemptCreateRequest request(String attemptId, String challenge) {
        return new AttemptCreateRequest(attemptId, challenge, "10000000-0000-4000-8000-000000000010", "0d4680bb-8249-4c33-b468-307b55bd0031", "caller-untrusted-sha");
    }

    private void certifyTemplate(String challenge) {
        jdbc.update("update practical_challenges set sanitized_template_commit_sha = version_commit_sha "
                + "where practical_challenge_id = ?", challenge);
    }

    private void assertAbsent(String attemptId) {
        // A failed provisioning keeps its FAILED row (the status is the durable answer); it never becomes READY.
        assertThat(attemptRows.findById(attemptId).map(AttemptEntity::isWorkspaceReady).orElse(false)).isFalse();
        assertThat(bindings.findById(attemptId)).isEmpty();
    }

    @Autowired
    private ar.edu.utn.frc.tup.p4.bugfix.infrastructure.BugFixBaselineRepository bugFixBaselines;

    @Test
    void pinsTheCertifiedBaselineAndRefusesNewAttemptsAfterAnUnvalidatedEdit() throws Exception {
        String challengeId = createChallenge(UUID.randomUUID().toString(),
                ar.edu.utn.frc.tup.p4.enums.ChallengeType.BUG_FIXING);
        certifyTemplate(challengeId);
        String testsSha = "b".repeat(40);
        jdbc.update("update practical_challenges set tests_version_commit_sha = ? where practical_challenge_id = ?",
                testsSha, challengeId);
        var challenge = challenges.findByIdWithType(challengeId).orElseThrow();
        var baseline = ar.edu.utn.frc.tup.p4.bugfix.infrastructure.BugFixBaselineEntity.pending(challengeId,
                challenge.getVersionCommitSha(), testsSha, Instant.now());
        baseline.complete(new ar.edu.utn.frc.tup.p4.bugfix.domain.BaselineOutcome(
                ar.edu.utn.frc.tup.p4.bugfix.domain.BaselineStatus.READY,
                java.util.List.of("T#max"), java.util.List.of(), null), Instant.now());
        bugFixBaselines.saveAndFlush(baseline);
        String attemptId = UUID.randomUUID().toString();
        attempts.start(request(attemptId, challengeId), "motor");

        assertThat(bindings.findById(attemptId).orElseThrow().getTypeRuleVersion())
                .isEqualTo(ar.edu.utn.frc.tup.p4.bugfix.application.BugFixGrading.NO_REGRESSION_RULE_VERSION);
        assertThat(attempts.findById(attemptId, "motor", false, true).getMandatoryCondition())
                .isEqualTo(new ar.edu.utn.frc.tup.p4.dtos.MandatoryConditionView("BUG_FIXING",
                        ar.edu.utn.frc.tup.p4.bugfix.application.BugFixGrading.NO_REGRESSION_RULE_VERSION));
        assertThat(bindings.findById(attemptId).orElseThrow().getBugFixBaselineId())
                .isEqualTo(baseline.getId());
        jdbc.update("update practical_challenges set tests_version_commit_sha = ? where practical_challenge_id = ?",
                "c".repeat(40), challengeId);
        assertThat(bindings.findById(attemptId).orElseThrow().getBugFixBaselineId())
                .isEqualTo(baseline.getId());
        assertThatThrownBy(() -> attempts.start(request(UUID.randomUUID().toString(), challengeId), "motor"))
                .isInstanceOf(ar.edu.utn.frc.tup.p4.bugfix.application.BugFixBaselineException.class);
    }

}
