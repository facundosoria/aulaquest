package ar.edu.utn.frc.tup.p4.assessment.regrade.application;

import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.exception.EvidenceAttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.AttemptRegrade;
import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.RegradeOutcome;
import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.RegradeStatus;
import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.exception.RegradeConflictException;
import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.exception.RegradeNotFoundException;
import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.exception.RegradeUnavailableException;
import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.exception.RegradeValidationException;
import ar.edu.utn.frc.tup.p4.assessment.regrade.infrastructure.AttemptRegradeRepository;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.CodeComment;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.CodeReview;
import ar.edu.utn.frc.tup.p4.assessment.review.infrastructure.AttemptCodeReviewRepository;
import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.engine.Verdict;
import ar.edu.utn.frc.tup.p4.engine.profile.EvaluationProfile;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringBaselineException;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.sandbox.FileContent;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Teacher re-correction rules: a published review of the same attempt, the frozen SHA, suggestions,
 * a pinned rubric, the runner port and the lost-result rule.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class AttemptRegradeServiceTest {

    private static final String ATTEMPT = "attempt-1";
    private static final String PROFESSOR = "professor-1";
    private static final String SHA = "c".repeat(40);
    private static final String OLD_SHA = "d".repeat(40);
    private static final Instant NOW = Instant.parse("2026-10-21T12:00:00Z");
    private static final UUID REVIEW = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID COMMENT = UUID.fromString("22222222-2222-2222-2222-222222222222");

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
        when(attempts.findById(ATTEMPT)).thenReturn(Optional.of(attempt));
        when(reviews.findInAttempt(ATTEMPT, REVIEW)).thenReturn(Optional.of(review(CodeReview.State.PUBLISHED)));
        when(reviews.findComments(REVIEW)).thenReturn(List.of(suggestion()));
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
    void aPublishedReviewOfTheSameAttemptIsRunAndStored() {
        when(runner.run(any())).thenReturn(RegradeOutcome.finished(RegradeStatus.COMPLETED,
                new BigDecimal("72.50"), Verdict.PASSED, List.of()));
        when(regrades.find(eq(ATTEMPT), any())).thenReturn(Optional.of(stored(RegradeStatus.COMPLETED)));

        AttemptRegrade result = service.request(ATTEMPT, PROFESSOR, REVIEW);

        assertThat(result.status()).isEqualTo(RegradeStatus.COMPLETED);
        ArgumentCaptor<RegradeRequest> request = ArgumentCaptor.forClass(RegradeRequest.class);
        verify(runner).run(request.capture());
        assertThat(request.getValue().files().get(0).getContent()).isEqualTo("a\nX\nc\n");
    }

    @Test
    void aDraftReviewIsRejectedWith400OnTheReviewField() {
        when(reviews.findInAttempt(ATTEMPT, REVIEW)).thenReturn(Optional.of(review(CodeReview.State.DRAFT)));

        assertThatThrownBy(() -> service.request(ATTEMPT, PROFESSOR, REVIEW))
                .isInstanceOf(RegradeValidationException.class)
                .satisfies(error -> assertThat(((RegradeValidationException) error).issues())
                        .extracting(issue -> issue.field()).containsExactly("code_review_id"));
        verify(regrades, never()).insert(any());
    }

    @Test
    void aReviewOfAnotherAttemptIsRejectedAsNotFound() {
        when(reviews.findInAttempt(ATTEMPT, REVIEW)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.request(ATTEMPT, PROFESSOR, REVIEW))
                .isInstanceOf(RegradeValidationException.class);
        verifyNoInteractions(runner);
    }

    @Test
    void aMissingReviewIdIsRejected() {
        assertThatThrownBy(() -> service.request(ATTEMPT, PROFESSOR, null))
                .isInstanceOf(RegradeValidationException.class);
    }

    @Test
    void anUnknownAttemptIsNotFound() {
        when(attempts.findById("missing")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.request("missing", PROFESSOR, REVIEW))
                .isInstanceOf(EvidenceAttemptNotFoundException.class);
    }

    @Test
    void aChangedSubmissionConflictsWith409() {
        AttemptEntity attempt = AttemptEntity.builder().id(ATTEMPT).build();
        attempt.recordSubmission(OLD_SHA);
        when(attempts.findById(ATTEMPT)).thenReturn(Optional.of(attempt));

        assertThatThrownBy(() -> service.request(ATTEMPT, PROFESSOR, REVIEW))
                .isInstanceOf(RegradeConflictException.class);
        verify(regrades, never()).insert(any());
    }

    @Test
    void aReviewWithPostPublicationRevisionsConflictsAndInsertsNothing() {
        when(reviews.hasRevisions(REVIEW)).thenReturn(true);

        assertThatThrownBy(() -> service.request(ATTEMPT, PROFESSOR, REVIEW))
                .isInstanceOf(RegradeConflictException.class)
                .hasMessage("The review has post-publication edits. Publish a new round to regrade it.");
        verify(regrades, never()).insert(any());
        verifyNoInteractions(inputs, runner);
    }

    @Test
    void aReviewWithoutRevisionsStillRegrades() {
        when(reviews.hasRevisions(REVIEW)).thenReturn(false);
        when(runner.run(any())).thenReturn(RegradeOutcome.finished(RegradeStatus.COMPLETED,
                new BigDecimal("72.50"), Verdict.PASSED, List.of()));
        when(regrades.find(eq(ATTEMPT), any())).thenReturn(Optional.of(stored(RegradeStatus.COMPLETED)));

        assertThat(service.request(ATTEMPT, PROFESSOR, REVIEW).status()).isEqualTo(RegradeStatus.COMPLETED);
        verify(regrades).insert(any());
    }

    @Test
    void aReviewWithoutSuggestionsHasNothingToRegradeAndReadsNothing() {
        when(reviews.findComments(REVIEW)).thenReturn(List.of(comment(null)));

        assertThatThrownBy(() -> service.request(ATTEMPT, PROFESSOR, REVIEW))
                .isInstanceOf(RegradeConflictException.class)
                .hasMessage(SuggestionApplier.NOTHING_TO_REGRADE);
        verifyNoInteractions(inputs, runner);
    }

    @Test
    void anAttemptWithoutPinnedRubricConflictsAndWritesNothing() {
        when(inputs.profile(any())).thenThrow(new RegradeConflictException("no pin"));

        assertThatThrownBy(() -> service.request(ATTEMPT, PROFESSOR, REVIEW))
                .isInstanceOf(RegradeConflictException.class);
        verify(regrades, never()).insert(any());
        verifyNoInteractions(runner);
    }

    @Test
    void aRefactoringBaselineRefusalDoesNotLeaveAPendingRow() {
        when(inputs.refactoringReferences(any())).thenThrow(new RefactoringBaselineException(HttpStatus.CONFLICT,
                PracticalErrorCode.PRACTICAL_REFACTORING_BASELINE_NOT_READY, "Baseline is pending"));

        assertThatThrownBy(() -> service.request(ATTEMPT, PROFESSOR, REVIEW))
                .isInstanceOf(RefactoringBaselineException.class);
        verify(regrades, never()).insert(any());
        verifyNoInteractions(runner);
    }

    @Test
    void aDeploymentWithoutRunnerAnswersUnavailable() {
        when(runnerProvider.getIfAvailable()).thenReturn(null);

        assertThatThrownBy(() -> service.request(ATTEMPT, PROFESSOR, REVIEW))
                .isInstanceOf(RegradeUnavailableException.class);
        verify(regrades, never()).insert(any());
    }

    @Test
    void aRunnerThatGivesNoResultIsStoredAsError() {
        when(runner.run(any())).thenReturn(null);
        when(regrades.find(eq(ATTEMPT), any())).thenReturn(Optional.of(stored(RegradeStatus.ERROR)));

        AttemptRegrade result = service.request(ATTEMPT, PROFESSOR, REVIEW);

        assertThat(result.status()).isEqualTo(RegradeStatus.ERROR);
        ArgumentCaptor<RegradeOutcome> recorded = outcomeCaptor();
        verify(regrades).record(any(), recorded.capture(), any());
        assertThat(recorded.getValue().status()).isEqualTo(RegradeStatus.ERROR);
    }

    @Test
    void aRunnerThatThrowsIsStoredAsErrorInsteadOfLeavingItPending() {
        when(runner.run(any())).thenThrow(new IllegalStateException("sandbox exploded"));
        when(regrades.find(eq(ATTEMPT), any())).thenReturn(Optional.of(stored(RegradeStatus.ERROR)));

        assertThat(service.request(ATTEMPT, PROFESSOR, REVIEW).status()).isEqualTo(RegradeStatus.ERROR);
    }

    @Test
    void thePendingRowIsStoredBeforeTheRunnerCanDispatchIt() {
        when(runner.run(any())).thenReturn(RegradeOutcome.pending("exec-1", null));
        when(regrades.find(eq(ATTEMPT), any())).thenReturn(Optional.of(stored(RegradeStatus.PENDING)));

        service.request(ATTEMPT, PROFESSOR, REVIEW);

        InOrder order = inOrder(regrades, runner);
        order.verify(regrades).insert(any());
        order.verify(runner).run(any());
        order.verify(regrades).record(any(), any(), any());
    }

    @Test
    void aPendingOutcomeKeepsTheExecutionAndStaysPending() {
        when(runner.run(any())).thenReturn(RegradeOutcome.pending("exec-1", null));
        when(regrades.find(eq(ATTEMPT), any())).thenReturn(Optional.of(stored(RegradeStatus.PENDING)));

        AttemptRegrade result = service.request(ATTEMPT, PROFESSOR, REVIEW);

        assertThat(result.status()).isEqualTo(RegradeStatus.PENDING);
        ArgumentCaptor<RegradeOutcome> recorded = outcomeCaptor();
        verify(regrades).record(any(), recorded.capture(), any());
        assertThat(recorded.getValue().sandboxExecutionId()).isEqualTo("exec-1");
    }

    @Test
    void aPendingRegradeOlderThanTheWaitIsShownAsLost() {
        AttemptRegrade old = stored(RegradeStatus.PENDING, NOW.minus(Duration.ofMinutes(31)));
        when(regrades.findByAttempt(ATTEMPT)).thenReturn(List.of(old));
        when(regrades.markLost(old.regradeId(), NOW)).thenReturn(true);

        AttemptRegrade shown = service.view(ATTEMPT).get(0);

        assertThat(shown.status()).isEqualTo(RegradeStatus.ERROR);
        assertThat(shown.errorReason()).isEqualTo(AttemptRegrade.RESULT_LOST);
    }

    @Test
    void aPendingRegradeWithinTheWaitStaysPending() {
        AttemptRegrade recent = stored(RegradeStatus.PENDING, NOW.minus(Duration.ofMinutes(5)));
        when(regrades.findByAttempt(ATTEMPT)).thenReturn(List.of(recent));

        assertThat(service.view(ATTEMPT).get(0).status()).isEqualTo(RegradeStatus.PENDING);
        verify(regrades, never()).markLost(any(), any());
    }

    @Test
    void anUnknownRegradeIdIsNotFound() {
        UUID missing = UUID.randomUUID();
        when(regrades.find(ATTEMPT, missing)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.find(ATTEMPT, missing)).isInstanceOf(RegradeNotFoundException.class);
    }

    private static CodeReview review(CodeReview.State state) {
        return new CodeReview(REVIEW, ATTEMPT, SHA, PROFESSOR, state, null, NOW, NOW,
                state == CodeReview.State.PUBLISHED ? NOW : null);
    }

    private static CodeComment suggestion() {
        return comment("X");
    }

    private static CodeComment comment(String suggestion) {
        return new CodeComment(COMMENT, REVIEW, "src/Main.java", 2, 2, "Rename it.", suggestion, NOW, NOW);
    }

    private static AttemptRegrade stored(RegradeStatus status) {
        return stored(status, NOW);
    }

    private static AttemptRegrade stored(RegradeStatus status, Instant requestedAt) {
        return new AttemptRegrade(UUID.randomUUID(), ATTEMPT, REVIEW, null, SHA, List.of(COMMENT), null, status,
                null, null, List.of(), null, PROFESSOR, requestedAt, null);
    }

    private static ArgumentCaptor<RegradeOutcome> outcomeCaptor() {
        return ArgumentCaptor.forClass(RegradeOutcome.class);
    }
}
