package ar.edu.utn.frc.tup.p4.assessment.regrade.application;

import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixBaselineException;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.exception.EvidenceAttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.AttemptRegrade;
import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.RegradeOutcome;
import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.RegradeStatus;
import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.exception.RegradeConflictException;
import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.exception.RegradeUnavailableException;
import ar.edu.utn.frc.tup.p4.assessment.regrade.infrastructure.AttemptRegradeRepository;
import ar.edu.utn.frc.tup.p4.assessment.review.infrastructure.AttemptCodeReviewRepository;
import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixEvaluationReferences;
import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.engine.Verdict;
import ar.edu.utn.frc.tup.p4.engine.profile.EvaluationProfile;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringEvaluationReferences;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.sandbox.FileContent;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.beans.factory.ObjectProvider;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The retest of a submission with {@link AttemptRegradeService#requestRetest}: the same frozen files, no
 * review, the same runners and the same stored row as any teacher re-correction.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class AttemptRegradeServiceRetestTest {

    private static final String ATTEMPT = "attempt-1";
    private static final String PROFESSOR = "professor-1";
    private static final String SHA = "c".repeat(40);
    private static final Instant NOW = Instant.parse("2026-10-30T12:00:00Z");

    @Mock
    private AttemptRegradeRepository regrades;
    @Mock
    private AttemptCodeReviewRepository reviews;
    @Mock
    private AttemptJpaRepository attempts;
    @Mock
    private RegradeInputs inputs;
    @Mock
    private ObjectProvider<RegradeRunner> runnerProvider;
    @Mock
    private RegradeRunner runner;
    @Mock
    private EvaluationProfile profile;

    private AttemptRegradeService service;

    @BeforeEach
    void wire() {
        service = new AttemptRegradeService(regrades, reviews, attempts, inputs, runnerProvider,
                Clock.fixed(NOW, ZoneOffset.UTC), 30);
        AttemptEntity attempt = AttemptEntity.builder().id(ATTEMPT).build();
        attempt.recordSubmission(SHA);
        when(attempts.findByIdWithEvaluationContext(ATTEMPT)).thenReturn(Optional.of(attempt));
        when(runnerProvider.getIfAvailable()).thenReturn(runner);
        when(runner.requiresLocalTestFiles()).thenReturn(true);
        when(inputs.files(ATTEMPT)).thenReturn(List.of(SourceFile.builder().path("src/Main.java")
                .content("a\nb\nc\n").build()));
        when(inputs.profile(any())).thenReturn(profile);
        when(inputs.tests(any(), any())).thenReturn(List.of(FileContent.builder().path("T.java")
                .content("class T {}").build()));
        when(inputs.latestCorrectionId(ATTEMPT)).thenReturn(UUID.randomUUID());
    }

    @Test
    void theFrozenFilesAreRunAsTheyAreAgainstTheCurrentTestsAndTheRowHasNoReview() {
        when(runner.run(any())).thenReturn(RegradeOutcome.finished(RegradeStatus.COMPLETED,
                new BigDecimal("88.00"), Verdict.PASSED, List.of()));
        when(regrades.find(eq(ATTEMPT), any())).thenReturn(Optional.of(stored()));

        AttemptRegrade result = service.requestRetest(ATTEMPT, PROFESSOR);

        assertThat(result.status()).isEqualTo(RegradeStatus.COMPLETED);
        ArgumentCaptor<AttemptRegrade> inserted = ArgumentCaptor.forClass(AttemptRegrade.class);
        verify(regrades).insert(inserted.capture());
        assertThat(inserted.getValue().codeReviewId()).isNull();
        assertThat(inserted.getValue().appliedCommentIds()).isEmpty();
        assertThat(inserted.getValue().submittedSha()).isEqualTo(SHA);
        assertThat(inserted.getValue().requestedBy()).isEqualTo(PROFESSOR);
        assertThat(inserted.getValue().status()).isEqualTo(RegradeStatus.PENDING);
        ArgumentCaptor<RegradeRequest> request = ArgumentCaptor.forClass(RegradeRequest.class);
        verify(runner).run(request.capture());
        assertThat(request.getValue().files().get(0).getContent()).isEqualTo("a\nb\nc\n");
        assertThat(request.getValue().testFiles()).hasSize(1);
        assertThat(request.getValue().bugFixReferences()).isNull();
        verify(regrades).record(eq(inserted.getValue().regradeId()), any(), eq(NOW));
    }

    @Test
    void theCurrentRubricOfTheChallengeIsUsedAndKeptWithTheRunWhenTheProfessorAsksForIt() {
        RegradeReferenceOverrides overrides = mock(RegradeReferenceOverrides.class);
        service.setReferenceOverrides(overrides);
        EvaluationProfile current = mock(EvaluationProfile.class);
        UUID currentId = UUID.randomUUID();
        when(inputs.currentProfile(any())).thenReturn(current);
        when(inputs.currentProfileId(any())).thenReturn(currentId);
        when(runner.run(any())).thenReturn(RegradeOutcome.pending("exec-1", null));
        when(regrades.find(eq(ATTEMPT), any())).thenReturn(Optional.of(stored()));

        service.requestRetest(ATTEMPT, PROFESSOR, true);

        ArgumentCaptor<RegradeRequest> request = ArgumentCaptor.forClass(RegradeRequest.class);
        verify(runner).run(request.capture());
        assertThat(request.getValue().profile()).isSameAs(current);
        ArgumentCaptor<AttemptRegrade> inserted = ArgumentCaptor.forClass(AttemptRegrade.class);
        verify(regrades).insert(inserted.capture());
        verify(overrides).recordProfile(inserted.getValue().regradeId(), currentId);
    }

    @Test
    void aBatchRunsAgainstTheTestsItPinnedNotTheOnesTheChallengeHasNow() {
        String pinned = "9".repeat(40);
        List<FileContent> pinnedTests = List.of(FileContent.builder().path("P.java").content("class P {}").build());
        when(inputs.testsAt(any(), any(), eq(pinned))).thenReturn(pinnedTests);
        when(runner.run(any())).thenReturn(RegradeOutcome.pending("exec-1", null));
        when(regrades.find(eq(ATTEMPT), any())).thenReturn(Optional.of(stored()));

        service.requestRetest(ATTEMPT, PROFESSOR, false, pinned);

        ArgumentCaptor<RegradeRequest> request = ArgumentCaptor.forClass(RegradeRequest.class);
        verify(runner).run(request.capture());
        assertThat(request.getValue().retestTestsSha()).isEqualTo(pinned);
        assertThat(request.getValue().testFiles()).isEqualTo(pinnedTests);
        verify(inputs, never()).tests(any(), any());
    }

    @Test
    void thePinnedRubricIsTheDefaultAndNothingIsKeptForIt() {
        RegradeReferenceOverrides overrides = mock(RegradeReferenceOverrides.class);
        service.setReferenceOverrides(overrides);
        when(runner.run(any())).thenReturn(RegradeOutcome.pending("exec-1", null));
        when(regrades.find(eq(ATTEMPT), any())).thenReturn(Optional.of(stored()));

        service.requestRetest(ATTEMPT, PROFESSOR);

        verify(inputs, never()).currentProfile(any());
        verify(overrides, never()).recordProfile(any(), any());
    }

    @Test
    void aRunnerThatResolvesItsOwnTestsIsNotGivenLocalTestFiles() {
        when(runner.requiresLocalTestFiles()).thenReturn(false);
        when(runner.run(any())).thenReturn(RegradeOutcome.pending("execution-1", null));
        when(regrades.find(eq(ATTEMPT), any())).thenReturn(Optional.of(stored()));

        service.requestRetest(ATTEMPT, PROFESSOR);

        ArgumentCaptor<RegradeRequest> request = ArgumentCaptor.forClass(RegradeRequest.class);
        verify(runner).run(request.capture());
        assertThat(request.getValue().testFiles()).isEmpty();
        verify(inputs, never()).tests(any(), any());
    }

    @Test
    void aRunnerThatFailsLeavesAnErrorRowInsteadOfAPendingOne() {
        when(runner.run(any())).thenThrow(new IllegalStateException("boom"));
        when(regrades.find(eq(ATTEMPT), any())).thenReturn(Optional.of(stored()));

        service.requestRetest(ATTEMPT, PROFESSOR);

        ArgumentCaptor<RegradeOutcome> outcome = ArgumentCaptor.forClass(RegradeOutcome.class);
        verify(regrades).record(any(), outcome.capture(), any());
        assertThat(outcome.getValue().status()).isEqualTo(RegradeStatus.ERROR);
    }

    @Test
    void anUnknownAttemptIsNotFound() {
        when(attempts.findByIdWithEvaluationContext("missing")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.requestRetest("missing", PROFESSOR))
                .isInstanceOf(EvidenceAttemptNotFoundException.class);
    }

    @Test
    void withoutARunnerTheDeploymentCannotRetest() {
        when(runnerProvider.getIfAvailable()).thenReturn(null);

        assertThatThrownBy(() -> service.requestRetest(ATTEMPT, PROFESSOR))
                .isInstanceOf(RegradeUnavailableException.class);
        verify(regrades, never()).insert(any());
    }

    @Test
    void anAttemptWithoutASubmissionHasNothingToRunAgain() {
        when(attempts.findByIdWithEvaluationContext(ATTEMPT))
                .thenReturn(Optional.of(AttemptEntity.builder().id(ATTEMPT).build()));

        assertThatThrownBy(() -> service.requestRetest(ATTEMPT, PROFESSOR))
                .isInstanceOf(RegradeConflictException.class);
        verify(regrades, never()).insert(any());
    }

    @Test
    void aBugFixingAttemptIsRunAgainstTheBaselineOfTheNewTestsAndThoseReferencesAreKeptWithTheRun() {
        RegradeReferenceOverrides overrides = mock(RegradeReferenceOverrides.class);
        service.setReferenceOverrides(overrides);
        BugFixEvaluationReferences pinned = new BugFixEvaluationReferences("t".repeat(40), "o".repeat(40),
                UUID.randomUUID().toString());
        BugFixEvaluationReferences fresh = new BugFixEvaluationReferences("t".repeat(40), "n".repeat(40),
                UUID.randomUUID().toString());
        when(inputs.references(any())).thenReturn(pinned);
        when(inputs.retestReferences(any(), any())).thenReturn(fresh);
        when(inputs.testsFor(any(), eq(fresh))).thenReturn(List.of(FileContent.builder().path("N.java")
                .content("class N {}").build()));
        when(runner.run(any())).thenReturn(RegradeOutcome.pending("exec-1", null));
        when(regrades.find(eq(ATTEMPT), any())).thenReturn(Optional.of(stored()));

        service.requestRetest(ATTEMPT, PROFESSOR);

        ArgumentCaptor<RegradeRequest> request = ArgumentCaptor.forClass(RegradeRequest.class);
        verify(runner).run(request.capture());
        assertThat(request.getValue().bugFixReferences()).isSameAs(fresh);
        assertThat(request.getValue().testFiles()).extracting(FileContent::getPath).containsExactly("N.java");
        ArgumentCaptor<AttemptRegrade> inserted = ArgumentCaptor.forClass(AttemptRegrade.class);
        verify(regrades).insert(inserted.capture());
        verify(overrides).recordBugFix(inserted.getValue().regradeId(), fresh);
        verify(inputs, never()).tests(any(), any());
    }

    @Test
    void aBugFixingAttemptWhoseNewBaselineIsNotReadyIsRefusedBeforeAnythingIsStored() {
        when(inputs.references(any())).thenReturn(new BugFixEvaluationReferences("t".repeat(40), "o".repeat(40),
                UUID.randomUUID().toString()));
        when(inputs.retestReferences(any(), any())).thenThrow(new BugFixBaselineException(
                org.springframework.http.HttpStatus.CONFLICT,
                ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode.PRACTICAL_BUG_FIX_BASELINE_NOT_READY, "not ready"));

        assertThatThrownBy(() -> service.requestRetest(ATTEMPT, PROFESSOR)).isInstanceOf(BugFixBaselineException.class);

        verify(regrades, never()).insert(any());
    }

    @Test
    void aRefactoringAttemptIsRunAgainstTheBaselineOfTheNewTestsAndThoseReferencesAreKeptWithTheRun() {
        RegradeReferenceOverrides overrides = mock(RegradeReferenceOverrides.class);
        service.setReferenceOverrides(overrides);
        RefactoringEvaluationReferences pinned = new RefactoringEvaluationReferences("t".repeat(40), "o".repeat(40),
                UUID.randomUUID().toString());
        RefactoringEvaluationReferences fresh = new RefactoringEvaluationReferences("t".repeat(40), "n".repeat(40),
                UUID.randomUUID().toString());
        when(inputs.refactoringReferences(any())).thenReturn(pinned);
        when(inputs.retestRefactoringReferences(any(), any(), any())).thenReturn(fresh);
        when(inputs.testsFor(any(), eq(fresh))).thenReturn(List.of(FileContent.builder().path("R.java")
                .content("class R {}").build()));
        when(runner.run(any())).thenReturn(RegradeOutcome.pending("exec-1", null));
        when(regrades.find(eq(ATTEMPT), any())).thenReturn(Optional.of(stored()));

        service.requestRetest(ATTEMPT, PROFESSOR);

        ArgumentCaptor<RegradeRequest> request = ArgumentCaptor.forClass(RegradeRequest.class);
        verify(runner).run(request.capture());
        assertThat(request.getValue().refactoringReferences()).isSameAs(fresh);
        assertThat(request.getValue().bugFixReferences()).isNull();
        assertThat(request.getValue().testFiles()).extracting(FileContent::getPath).containsExactly("R.java");
        ArgumentCaptor<AttemptRegrade> inserted = ArgumentCaptor.forClass(AttemptRegrade.class);
        verify(regrades).insert(inserted.capture());
        verify(overrides).recordRefactoring(inserted.getValue().regradeId(), fresh);
        verify(overrides, never()).recordBugFix(any(), any());
        verify(inputs, never()).tests(any(), any());
    }

    @Test
    void aRefactoringRetestPicksTheBaselineOfTheStyleChecksOfThePinnedRubric() {
        var checks = java.util.Set.of(ar.edu.utn.frc.tup.p4.engine.staticanalysis.StyleCheck.NAMING);
        when(profile.getStyleChecks()).thenReturn(checks);
        RefactoringEvaluationReferences fresh = new RefactoringEvaluationReferences("t".repeat(40), "n".repeat(40),
                UUID.randomUUID().toString());
        when(inputs.refactoringReferences(any())).thenReturn(fresh);
        when(inputs.retestRefactoringReferences(any(), eq(checks), any())).thenReturn(fresh);
        when(inputs.testsFor(any(), eq(fresh))).thenReturn(List.of(FileContent.builder().path("R.java")
                .content("class R {}").build()));
        when(runner.run(any())).thenReturn(RegradeOutcome.pending("exec-1", null));
        when(regrades.find(eq(ATTEMPT), any())).thenReturn(Optional.of(stored()));

        service.requestRetest(ATTEMPT, PROFESSOR);

        verify(inputs).retestRefactoringReferences(any(), eq(checks), any());
    }

    @Test
    void aRefactoringRetestWithTheCurrentRubricPicksTheBaselineOfTheCurrentStyleChecks() {
        var pinnedChecks = java.util.Set.of(ar.edu.utn.frc.tup.p4.engine.staticanalysis.StyleCheck.NAMING);
        var currentChecks = java.util.Set.of(ar.edu.utn.frc.tup.p4.engine.staticanalysis.StyleCheck.LONG_METHOD);
        EvaluationProfile current = mock(EvaluationProfile.class);
        when(current.getStyleChecks()).thenReturn(currentChecks);
        org.mockito.Mockito.lenient().when(profile.getStyleChecks()).thenReturn(pinnedChecks);
        when(inputs.currentProfile(any())).thenReturn(current);
        when(inputs.currentProfileId(any())).thenReturn(UUID.randomUUID());
        RefactoringEvaluationReferences fresh = new RefactoringEvaluationReferences("t".repeat(40), "n".repeat(40),
                UUID.randomUUID().toString());
        when(inputs.refactoringReferences(any())).thenReturn(fresh);
        when(inputs.retestRefactoringReferences(any(), eq(currentChecks), any())).thenReturn(fresh);
        when(inputs.testsFor(any(), eq(fresh))).thenReturn(List.of(FileContent.builder().path("R.java")
                .content("class R {}").build()));
        when(runner.run(any())).thenReturn(RegradeOutcome.pending("exec-1", null));
        when(regrades.find(eq(ATTEMPT), any())).thenReturn(Optional.of(stored()));

        service.requestRetest(ATTEMPT, PROFESSOR, true);

        verify(inputs).retestRefactoringReferences(any(), eq(currentChecks), any());
        verify(inputs, never()).retestRefactoringReferences(any(), eq(pinnedChecks), any());
    }

    private static AttemptRegrade stored() {
        return new AttemptRegrade(UUID.randomUUID(), ATTEMPT, null, UUID.randomUUID(), SHA, List.of(), null,
                RegradeStatus.COMPLETED, new BigDecimal("88.00"), Verdict.PASSED, List.of(), null, PROFESSOR, NOW,
                NOW);
    }
}
