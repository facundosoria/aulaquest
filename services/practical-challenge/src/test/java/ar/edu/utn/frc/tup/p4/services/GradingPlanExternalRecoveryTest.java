package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.CodeReviewConflictException;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.GradingPublicationRejectedException;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.GradingReviewFailedException;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingInferenceState;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingPlanAiRecoveryProperties;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanItemResult;
import ar.edu.utn.frc.tup.p4.entities.GradingPlanRunItemEntity;
import ar.edu.utn.frc.tup.p4.entities.LlmGradingInferenceEntity;
import ar.edu.utn.frc.tup.p4.repositories.GradingPlanRunItemJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradingPlanRunJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.LlmGradingInferenceJpaRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Pageable;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class GradingPlanExternalRecoveryTest {
    private static final Duration GRACE = Duration.ofMinutes(2);
    private static final Duration WINDOW = Duration.ofMinutes(30);

    private final Instant now = Instant.parse("2026-11-04T10:30:00Z");
    private final UUID runId = UUID.randomUUID();
    private final UUID operation = UUID.randomUUID();
    private final GradingPlanRunJpaRepository runs = mock(GradingPlanRunJpaRepository.class);
    private final GradingPlanRunItemJpaRepository items = mock(GradingPlanRunItemJpaRepository.class);
    private final LlmGradingInferenceJpaRepository inferences = mock(LlmGradingInferenceJpaRepository.class);
    private final GradingPlanLlmAcceptanceService components = mock(GradingPlanLlmAcceptanceService.class);
    private final GradingInferenceRetryService retries = mock(GradingInferenceRetryService.class);
    private final GradingPlanRunService coordinator = mock(GradingPlanRunService.class);
    private final GradingInferenceResendService resends = mock(GradingInferenceResendService.class);
    private final LlmGradingInferenceEntity inference = mock(LlmGradingInferenceEntity.class);
    private GradingPlanExternalRecovery recovery;

    @BeforeEach
    void setUp() {
        recovery = new GradingPlanExternalRecovery(runs, items, inferences, components, retries, coordinator,
                Clock.fixed(now, ZoneOffset.UTC), resends,
                new GradingPlanAiRecoveryProperties(Duration.ofMinutes(10), Duration.ofMinutes(30),
                        List.of(Duration.ofHours(1), Duration.ofHours(3), Duration.ofHours(6), Duration.ofHours(24))));
        var item = mock(GradingPlanRunItemEntity.class);
        when(item.getId()).thenReturn(operation);
        when(item.getItemId()).thenReturn("documentacion_del_codigo");
        when(item.getState()).thenReturn(GradingPlanItemResult.State.WAITING_EXTERNAL);
        when(runs.findWaitingExternal(any(), any(), any(Pageable.class))).thenReturn(List.of(runId));
        when(items.findAllByRunIdOrderByItemId(runId)).thenReturn(List.of(item));
        when(inferences.findById(operation)).thenReturn(Optional.of(inference));
        when(inference.getState()).thenReturn(GradingInferenceState.COMPLETED);
    }

    @Test
    void aTerminalFailureOfTheIndependentReviewSendsTheItemToReviewWithoutWaitingForTheWindow() {
        when(inference.currentAttemptStartedAt()).thenReturn(now.minus(Duration.ofMinutes(5)));
        doThrow(new GradingReviewFailedException("Grading feedback review failed terminally"))
                .when(components).accept(operation);
        when(components.reject(operation, GradingPlanRunService.ReviewReason.INFERENCE_UNAVAILABLE)).thenReturn(true);

        int resolved = recovery.reconcile(25, GRACE, WINDOW);

        assertThat(resolved).isEqualTo(1);
        verify(components).reject(operation, GradingPlanRunService.ReviewReason.INFERENCE_UNAVAILABLE);
    }

    @Test
    void aFailedReviewSendsTheGradingAgainInsteadOfToReview() {
        when(inference.currentAttemptStartedAt()).thenReturn(now.minus(Duration.ofMinutes(5)));
        doThrow(new GradingReviewFailedException("Grading feedback review failed terminally"))
                .when(components).accept(operation);
        when(retries.retryAfterCompleted(operation, "REVIEW_FAILED", null)).thenReturn(true);

        int resolved = recovery.reconcile(25, GRACE, WINDOW);

        assertThat(resolved).isZero();
        verify(components, never()).reject(any(), any());
    }

    @Test
    void aRejectedFeedbackIsSentBackToTheModelWithItsViolation() {
        when(inference.currentAttemptStartedAt()).thenReturn(now.minus(Duration.ofMinutes(5)));
        doThrow(new GradingPublicationRejectedException("rejected", "SOLUTION")).when(components).accept(operation);
        when(retries.retryAfterCompleted(operation, "FEEDBACK_REJECTED", "review: SOLUTION")).thenReturn(true);

        assertThat(recovery.reconcile(25, GRACE, WINDOW)).isZero();

        verify(components, never()).reject(any(), any());
    }

    @Test
    void aRejectedFeedbackWithoutRetryLeftStillEndsInReview() {
        when(inference.currentAttemptStartedAt()).thenReturn(now.minus(Duration.ofMinutes(5)));
        doThrow(new GradingPublicationRejectedException("rejected", "UNSAFE_TEXT")).when(components).accept(operation);
        when(retries.retryAfterCompleted(operation, "FEEDBACK_REJECTED", "review: UNSAFE_TEXT")).thenReturn(false);
        when(components.reject(operation, GradingPlanRunService.ReviewReason.PUBLICATION_SAFETY_REJECTED))
                .thenReturn(true);

        assertThat(recovery.reconcile(25, GRACE, WINDOW)).isEqualTo(1);
    }

    @Test
    void aTransientFailureOfTheReviewKeepsWaitingInsideTheWindow() {
        when(inference.currentAttemptStartedAt()).thenReturn(now.minus(Duration.ofMinutes(5)));
        doThrow(new CodeReviewConflictException("Grading feedback review is unavailable"))
                .when(components).accept(operation);

        int resolved = recovery.reconcile(25, GRACE, WINDOW);

        assertThat(resolved).isZero();
        verify(components, never()).reject(any(), any());
    }

    @Test
    void aTransientFailureOfTheReviewEndsInReviewOnceTheWindowIsOver() {
        when(inference.currentAttemptStartedAt()).thenReturn(now.minus(Duration.ofMinutes(31)));
        doThrow(new CodeReviewConflictException("Grading feedback review is unavailable"))
                .when(components).accept(operation);
        when(components.reject(operation, GradingPlanRunService.ReviewReason.TECHNICAL_FAILURE)).thenReturn(true);

        int resolved = recovery.reconcile(25, GRACE, WINDOW);

        assertThat(resolved).isEqualTo(1);
        verify(components).reject(operation, GradingPlanRunService.ReviewReason.TECHNICAL_FAILURE);
    }

    @Test
    void aDefinitiveSafetyVerdictStillEndsInReviewWithItsOwnReason() {
        when(inference.currentAttemptStartedAt()).thenReturn(now.minus(Duration.ofMinutes(5)));
        doThrow(new GradingPublicationRejectedException("Grading output has not passed publication safety review"))
                .when(components).accept(operation);
        when(components.reject(operation, GradingPlanRunService.ReviewReason.PUBLICATION_SAFETY_REJECTED))
                .thenReturn(true);

        int resolved = recovery.reconcile(25, GRACE, WINDOW);

        assertThat(resolved).isEqualTo(1);
        verify(components).reject(operation, GradingPlanRunService.ReviewReason.PUBLICATION_SAFETY_REJECTED);
    }

    @Test
    void aRejectedOperationIsNamedByItsOutcomeCode() {
        when(inference.currentAttemptStartedAt()).thenReturn(now.minus(Duration.ofMinutes(5)));
        when(inference.getState()).thenReturn(GradingInferenceState.REJECTED);
        when(inference.getOutcomeCode()).thenReturn("REQUEST_TOO_LARGE");
        when(retries.scheduleRetry(operation)).thenReturn(false);
        when(components.reject(operation, GradingPlanRunService.ReviewReason.REQUEST_TOO_LARGE)).thenReturn(true);

        assertThat(recovery.reconcile(25, GRACE, WINDOW)).isEqualTo(1);
        verify(components).reject(operation, GradingPlanRunService.ReviewReason.REQUEST_TOO_LARGE);
    }

    @Test
    void anyOtherRejectionKeepsTheGenericReason() {
        when(inference.currentAttemptStartedAt()).thenReturn(now.minus(Duration.ofMinutes(5)));
        when(inference.getState()).thenReturn(GradingInferenceState.REJECTED);
        when(inference.getOutcomeCode()).thenReturn("PROVIDER_ERROR");
        when(retries.scheduleRetry(operation)).thenReturn(false);
        when(components.reject(operation, GradingPlanRunService.ReviewReason.INFERENCE_FAILED)).thenReturn(true);

        assertThat(recovery.reconcile(25, GRACE, WINDOW)).isEqualTo(1);
        verify(components).reject(operation, GradingPlanRunService.ReviewReason.INFERENCE_FAILED);
    }

    private void outstanding(Duration age, String waitReason, Instant holdUntil) {
        when(inference.getState()).thenReturn(GradingInferenceState.UNKNOWN);
        when(inference.getCreatedAt()).thenReturn(now.minus(age));
        when(inference.currentAttemptStartedAt()).thenReturn(now.minus(age));
        when(inference.getAiWaitReason()).thenReturn(waitReason);
        when(inference.getAiHoldUntil()).thenReturn(holdUntil);
        when(components.reject(operation, GradingPlanRunService.ReviewReason.INFERENCE_TIMEOUT)).thenReturn(true);
    }

    @Test
    void anUnknownItemIsResentInsteadOfGoingToReviewAfterTheResendWindow() {
        outstanding(Duration.ofMinutes(11), null, null);
        when(resends.resend(operation, now)).thenReturn(true);

        assertThat(recovery.reconcile(25, GRACE, WINDOW)).isZero();
        verify(resends).resend(operation, now);
        verify(components, never()).reject(any(), any());
    }

    @Test
    void anUnknownItemYoungerThanTheResendWindowKeepsWaiting() {
        outstanding(Duration.ofMinutes(9), null, null);

        assertThat(recovery.reconcile(25, GRACE, WINDOW)).isZero();
        verify(resends, never()).resend(any(), any());
        verify(components, never()).reject(any(), any());
    }

    @Test
    void aTimedOutAiItemWaitsInTheBackgroundInsteadOfGoingToReview() {
        outstanding(Duration.ofMinutes(31), null, null);
        Instant firstRetry = now.minus(Duration.ofMinutes(31)).plus(Duration.ofHours(1));
        when(components.awaitAi(operation, firstRetry)).thenReturn(true);

        assertThat(recovery.reconcile(25, GRACE, WINDOW)).isEqualTo(1);
        verify(components).awaitAi(operation, firstRetry);
        verify(components, never()).reject(any(), any());
    }

    @Test
    void anExhaustedBudgetGoesStraightToTheProvisionalGrade() {
        when(inference.getCreatedAt()).thenReturn(now.minus(Duration.ofMinutes(5)));
        when(inference.currentAttemptStartedAt()).thenReturn(now.minus(Duration.ofMinutes(5)));
        when(inference.getState()).thenReturn(GradingInferenceState.REJECTED);
        when(inference.getOutcomeCode()).thenReturn("BUDGET_EXHAUSTED");
        Instant firstRetry = now.minus(Duration.ofMinutes(5)).plus(Duration.ofHours(1));
        when(components.awaitAi(operation, firstRetry)).thenReturn(true);

        assertThat(recovery.reconcile(25, GRACE, WINDOW)).isEqualTo(1);
        verify(components).awaitAi(operation, firstRetry);
        verify(retries, never()).scheduleRetry(operation);
        verify(components, never()).reject(any(), any());
    }

    @Test
    void aRequestTooLargeStillGoesToReview() {
        when(inference.getCreatedAt()).thenReturn(now.minus(Duration.ofMinutes(40)));
        when(inference.currentAttemptStartedAt()).thenReturn(now.minus(Duration.ofMinutes(5)));
        when(inference.getState()).thenReturn(GradingInferenceState.REJECTED);
        when(inference.getOutcomeCode()).thenReturn("REQUEST_TOO_LARGE");
        when(retries.scheduleRetry(operation)).thenReturn(false);
        when(components.reject(operation, GradingPlanRunService.ReviewReason.REQUEST_TOO_LARGE)).thenReturn(true);

        assertThat(recovery.reconcile(25, GRACE, WINDOW)).isEqualTo(1);
        verify(components).reject(operation, GradingPlanRunService.ReviewReason.REQUEST_TOO_LARGE);
        verify(components, never()).awaitAi(any(), any());
    }

    @Test
    void anOperationHeldByPolicyIsNeverResent() {
        outstanding(Duration.ofMinutes(31), "TEACHER_KEY_UNAVAILABLE", now.plus(Duration.ofHours(2)));

        recovery.reconcile(25, GRACE, WINDOW);

        verify(resends, never()).resend(any(), any());
    }

    @Test
    void anOperationHeldByPolicyIsNotLateAfterTheWindowWhileItsHoldLasts() {
        outstanding(Duration.ofMinutes(31), "TEACHER_KEY_UNAVAILABLE", now.plus(Duration.ofHours(2)));

        assertThat(recovery.reconcile(25, GRACE, WINDOW)).isZero();
        verify(components, never()).reject(any(), any());
    }

    @Test
    void anOperationHeldByPolicyGoesToReviewOnceItsHoldIsOver() {
        outstanding(Duration.ofHours(3), "TEACHER_KEY_UNAVAILABLE", now.minusSeconds(1));
        when(components.awaitAi(operation, now.plus(Duration.ofHours(3)))).thenReturn(true);

        assertThat(recovery.reconcile(25, GRACE, WINDOW)).isEqualTo(1);
        verify(components).awaitAi(operation, now.plus(Duration.ofHours(3)));
    }

    @Test
    void anOperationWithoutAPolicyWaitStillStopsHoldingTheGradeAfterTheWindow() {
        outstanding(Duration.ofMinutes(31), null, null);
        when(components.awaitAi(any(), any())).thenReturn(true);

        assertThat(recovery.reconcile(25, GRACE, WINDOW)).isEqualTo(1);
        verify(components).awaitAi(any(), any());
    }

    @Test
    void aFailureNoAiCouldRunIsNamedForTheTeacherAndNeverRetriedHere() {
        when(inference.getCreatedAt()).thenReturn(now.minus(Duration.ofMinutes(5)));
        when(inference.currentAttemptStartedAt()).thenReturn(now.minus(Duration.ofMinutes(5)));
        when(inference.getState()).thenReturn(GradingInferenceState.REJECTED);
        when(inference.getOutcomeCode()).thenReturn("AI_UNAVAILABLE_MANUAL");
        when(retries.scheduleRetry(operation)).thenReturn(false);
        when(components.reject(operation, GradingPlanRunService.ReviewReason.AI_UNAVAILABLE)).thenReturn(true);

        assertThat(recovery.reconcile(25, GRACE, WINDOW)).isEqualTo(1);
        verify(components).reject(operation, GradingPlanRunService.ReviewReason.AI_UNAVAILABLE);
    }
}
