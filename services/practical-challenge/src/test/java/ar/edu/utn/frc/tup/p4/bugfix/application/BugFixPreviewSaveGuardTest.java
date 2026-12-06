package ar.edu.utn.frc.tup.p4.bugfix.application;

import ar.edu.utn.frc.tup.p4.bugfix.domain.BaselineOutcome;
import ar.edu.utn.frc.tup.p4.bugfix.domain.BaselineStatus;
import ar.edu.utn.frc.tup.p4.bugfix.domain.DraftSnapshot;
import ar.edu.utn.frc.tup.p4.bugfix.domain.PreviewTestSource;
import ar.edu.utn.frc.tup.p4.bugfix.infrastructure.BugFixPreviewEntity;
import ar.edu.utn.frc.tup.p4.bugfix.infrastructure.BugFixPreviewRepository;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class BugFixPreviewSaveGuardTest {

    private static final String OPERATION = "save-1";
    private static final String MESSAGE = "Fix the public code";
    private static final List<String> DELETIONS = List.of("src/main/java/Old.java");
    private static final Map<String, String> REFS = Map.of(
            "refs/heads/main", "0".repeat(40), "refs/heads/tests", "0".repeat(40));
    private static final List<WorkspaceFile> FILES = List.of(
            new WorkspaceFile("src/main/java/Calc.java", "class Calc {}"),
            new WorkspaceFile("src/test/java/PublicTest.java", "class PublicTest {}"),
            new WorkspaceFile("tests/src/test/java/PrivateTest.java", "class PrivateTest {}"),
            new WorkspaceFile("tests/grading.yml", "profile: java21-junit"));

    private final BugFixPreviewRepository previews = mock(BugFixPreviewRepository.class);
    private final BugFixPreviewService executions = mock(BugFixPreviewService.class);
    private final ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateWriteCoordinator versions =
            mock(ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateWriteCoordinator.class);
    private final BugFixPreviewSaveGuard guard = new BugFixPreviewSaveGuard(previews, executions, versions);
    private final PracticalChallengeEntity challenge = PracticalChallengeEntity.builder().id("challenge-1")
            .challengeType(ChallengeTypeEntity.builder().id("java-bug-fixing-v1").build()).build();

    @Test
    void everyNewSaveStartsItsOwnExecutionEvenWithAnOlderReadyResult() {
        givenExecution(BugFixPreviewStatus.READY);
        when(executions.request(challenge.getId(), "owner", FILES, PreviewTestSource.DRAFT, "save-2",
                BugFixPreviewSaveGuard.requestDigest(FILES, MESSAGE, DELETIONS, REFS)))
                .thenReturn(BugFixPreviewView.builder().previewId(UUID.randomUUID().toString()).build());

        assertThatThrownBy(() -> guard.validateForSave(challenge, "owner",
                request(MESSAGE, DELETIONS, REFS, "save-2"))).isInstanceOf(BugFixSavePendingException.class);
        verify(executions).request(challenge.getId(), "owner", FILES, PreviewTestSource.DRAFT, "save-2",
                BugFixPreviewSaveGuard.requestDigest(FILES, MESSAGE, DELETIONS, REFS));
    }

    @Test
    void resumingTheSamePendingSaveDoesNotStartAnotherExecution() {
        givenExecution(BugFixPreviewStatus.PENDING);
        assertThatThrownBy(() -> guard.validateForSave(challenge, "owner", request()))
                .isInstanceOfSatisfying(BugFixSavePendingException.class,
                        pending -> assertThat(pending.getOperationId()).isEqualTo(OPERATION));
        verifyNoInteractions(executions);
    }

    @ParameterizedTest
    @CsvSource({"INVALID,PRACTICAL_BUG_FIX_PREVIEW_INVALID", "FAILED,PRACTICAL_BUG_FIX_PREVIEW_FAILED"})
    void rejectsAnInvalidOrFailedSaveExecution(BugFixPreviewStatus status, PracticalErrorCode expected) {
        givenExecution(status);
        assertThatThrownBy(() -> guard.validateForSave(challenge, "owner", request()))
                .isInstanceOfSatisfying(BugFixBaselineException.class,
                        failure -> assertThat(failure.getCode()).isEqualTo(expected));
        assertThatThrownBy(() -> guard.requireReady(challenge, FILES, OPERATION))
                .isInstanceOf(BugFixBaselineException.class);
        verifyNoInteractions(executions);
    }

    @Test
    void onlyTheReadyExecutionOfThisSaveAuthorizesWriting() {
        givenExecution(BugFixPreviewStatus.READY);
        guard.validateForSave(challenge, "owner", request());
        guard.requireReady(challenge, FILES, OPERATION);
        assertThatThrownBy(() -> guard.requireReady(challenge, FILES, "another-save"))
                .isInstanceOf(BugFixBaselineException.class);
        verifyNoInteractions(executions);
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 1, 2, 3})
    void changesDuringValidationAreRefusedBeforeCommit(int index) {
        givenExecution(BugFixPreviewStatus.READY);
        List<WorkspaceFile> changed = new ArrayList<>(FILES);
        WorkspaceFile file = changed.get(index);
        changed.set(index, new WorkspaceFile(file.path(), file.content() + " changed"));
        assertThatThrownBy(() -> guard.requireReady(challenge, changed, OPERATION))
                .isInstanceOfSatisfying(BugFixBaselineException.class,
                        failure -> assertThat(failure.getCode()).isEqualTo(PracticalErrorCode.PRACTICAL_BUG_FIX_PREVIEW_STALE));
    }

    @Test
    void aChangedMessageOrRefsUnderTheSameOperationIsRejected() {
        givenExecution(BugFixPreviewStatus.READY);

        assertThatThrownBy(() -> guard.validateForSave(challenge, "owner",
                request(MESSAGE + " changed", DELETIONS, REFS, OPERATION)))
                .isInstanceOfSatisfying(BugFixBaselineException.class,
                        failure -> assertThat(failure.getCode()).isEqualTo(
                                PracticalErrorCode.PRACTICAL_BUG_FIX_PREVIEW_STALE));
        assertThatThrownBy(() -> guard.validateForSave(challenge, "owner", request(MESSAGE, DELETIONS,
                Map.of("refs/heads/main", "a".repeat(40), "refs/heads/tests", "0".repeat(40)), OPERATION)))
                .isInstanceOfSatisfying(BugFixBaselineException.class,
                        failure -> assertThat(failure.getCode()).isEqualTo(
                                PracticalErrorCode.PRACTICAL_BUG_FIX_PREVIEW_STALE));
    }

    @Test
    void aChangedPayloadOnAPendingOperationIsRejectedBeforeThePendingAnswer() {
        givenExecution(BugFixPreviewStatus.PENDING);

        assertThatThrownBy(() -> guard.validateForSave(challenge, "owner",
                request(MESSAGE + " changed", DELETIONS, REFS, OPERATION)))
                .isInstanceOfSatisfying(BugFixBaselineException.class,
                        failure -> assertThat(failure.getCode()).isEqualTo(
                                PracticalErrorCode.PRACTICAL_BUG_FIX_PREVIEW_STALE));
    }

    @Test
    void aChangedDeletionListUnderTheSameOperationIsRejected() {
        givenExecution(BugFixPreviewStatus.READY);

        assertThatThrownBy(() -> guard.validateForSave(challenge, "owner",
                request(MESSAGE, List.of("src/main/java/Another.java"), REFS, OPERATION)))
                .isInstanceOfSatisfying(BugFixBaselineException.class,
                        failure -> assertThat(failure.getCode()).isEqualTo(
                                PracticalErrorCode.PRACTICAL_BUG_FIX_PREVIEW_STALE));
    }

    @Test
    void aLegacyPreviewWithoutARequestDigestDoesNotAuthorizeANewSave() {
        givenExecution(BugFixPreviewStatus.READY);
        BugFixPreviewEntity legacy = BugFixPreviewEntity.pending(BugFixPreviewRun.builder()
                .challengeId(challenge.getId()).repositoryUrl("org/template").language(ProgrammingLanguage.JAVA)
                .testSource(PreviewTestSource.DRAFT).snapshotDigest(DraftSnapshot.digestOf(FILES))
                .privateTestClasses(List.of("PrivateTest")).build(), "[]", Instant.now());
        legacy.forSave(OPERATION);
        legacy.complete(new BaselineOutcome(BaselineStatus.READY, List.of("PrivateTest#detectsBug"),
                List.of("PublicTest#regression"), null), Instant.now());
        when(previews.findByChallengeIdAndSaveOperationId(challenge.getId(), OPERATION))
                .thenReturn(Optional.of(legacy));

        assertThatThrownBy(() -> guard.validateForSave(challenge, "owner", request()))
                .isInstanceOfSatisfying(BugFixBaselineException.class,
                        failure -> assertThat(failure.getCode()).isEqualTo(
                                PracticalErrorCode.PRACTICAL_BUG_FIX_PREVIEW_STALE));
    }

    @Test
    void optionalPreviewsAloneCannotAuthorizePublication() {
        assertThat(guard.problem(challenge, FILES)).contains(PracticalErrorCode.PRACTICAL_BUG_FIX_PREVIEW_REQUIRED);
        verifyNoInteractions(previews);
    }

    @Test
    void aReadySaveValidationCannotPublishBeforeTheWriteIsAccepted() {
        givenExecution(BugFixPreviewStatus.READY);
        assertThat(guard.problem(challenge, FILES)).contains(PracticalErrorCode.PRACTICAL_BUG_FIX_PREVIEW_REQUIRED);
        var accepted = new ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateVersion(
                UUID.randomUUID(), challenge.getId(), 1,
                ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateVersionSource.WEB, OPERATION,
                ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateVersionState.ACCEPTED,
                null, Instant.now(), Instant.now(), null);
        when(versions.latestAccepted(challenge.getId())).thenReturn(Optional.of(accepted));
        assertThat(guard.problem(challenge, FILES)).isEmpty();
    }

    @Test
    void leavesOtherChallengeTypesUnchanged() {
        guard.requireReady(PracticalChallengeEntity.builder().id("algorithm").build(), FILES, OPERATION);
        verifyNoInteractions(previews, executions);
    }

    @ParameterizedTest
    @ValueSource(strings = {"BASELINE:baseline", "GIT:teacher-push", "WEB:statement:legacy"})
    void versionsWithoutSaveValidationRequireAnExplicitWebResave(String scenario) {
        String[] parts = scenario.split(":", 2);
        var version = new ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateVersion(
                UUID.randomUUID(), challenge.getId(), 1,
                ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateVersionSource.valueOf(parts[0]),
                parts[1], ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateVersionState.ACCEPTED,
                null, Instant.now(), Instant.now(), null);
        when(versions.latestAccepted(challenge.getId())).thenReturn(Optional.of(version));

        assertThat(guard.problem(challenge, FILES)).contains(PracticalErrorCode.PRACTICAL_BUG_FIX_PREVIEW_REQUIRED);
        verifyNoInteractions(executions);
    }

    private static BugFixPreviewSaveGuard.SaveRequest request() {
        return request(MESSAGE, DELETIONS, REFS, OPERATION);
    }

    private static BugFixPreviewSaveGuard.SaveRequest request(String message, List<String> deletions,
            Map<String, String> refs, String operationId) {
        return new BugFixPreviewSaveGuard.SaveRequest(FILES, message, deletions, refs, operationId);
    }

    private void givenExecution(BugFixPreviewStatus status) {
        givenExecution(status, "Execution result");
    }

    @ParameterizedTest
    @CsvSource({
            "The original code or its tests do not compile: diagnostics,PRACTICAL_BUG_FIX_PREVIEW_COMPILATION_FAILED",
            "No private test ran; add at least one private test,PRACTICAL_BUG_FIX_PREVIEW_NO_PRIVATE_TESTS",
            "The test run was incomplete,PRACTICAL_BUG_FIX_PREVIEW_EXECUTION_INCOMPLETE",
            "The preview did not finish before its deadline; run it again,PRACTICAL_BUG_FIX_PREVIEW_TIMEOUT"
    })
    void rejectsFailedSavesWithTheSpecificExecutionCode(String reason, PracticalErrorCode expected) {
        givenExecution(BugFixPreviewStatus.FAILED, reason);
        assertThatThrownBy(() -> guard.requireReady(challenge, FILES, OPERATION))
                .isInstanceOfSatisfying(BugFixBaselineException.class,
                        failure -> assertThat(failure.getCode()).isEqualTo(expected));
    }

    private void givenExecution(BugFixPreviewStatus status, String reason) {
        BugFixPreviewRun run = BugFixPreviewRun.builder().challengeId(challenge.getId())
                .repositoryUrl("org/template").language(ProgrammingLanguage.JAVA)
                .testSource(PreviewTestSource.DRAFT).snapshotDigest(DraftSnapshot.digestOf(FILES))
                .privateTestClasses(List.of("PrivateTest")).build();
        BugFixPreviewEntity preview = BugFixPreviewEntity.pending(run, "[]", Instant.now());
        preview.forSave(OPERATION, BugFixPreviewSaveGuard.requestDigest(FILES, MESSAGE, DELETIONS, REFS));
        if (status != BugFixPreviewStatus.PENDING) {
            List<String> failing = status == BugFixPreviewStatus.READY
                    ? List.of("PrivateTest#detectsBug", "PublicTest#regression") : List.of();
            preview.complete(new BaselineOutcome(BaselineStatus.valueOf(status.name()), failing,
                    List.of("PrivateTest#otherCase"), reason), Instant.now());
        }
        when(previews.findByChallengeIdAndSaveOperationId(challenge.getId(), OPERATION))
                .thenReturn(Optional.of(preview));
    }
}
