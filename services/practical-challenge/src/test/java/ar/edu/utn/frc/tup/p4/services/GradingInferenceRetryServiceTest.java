package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingAiMetrics;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingInferenceState;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingRetryProperties;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanItemResult;
import ar.edu.utn.frc.tup.p4.entities.LlmGradingInferenceEntity;
import ar.edu.utn.frc.tup.p4.repositories.GradingPlanRunItemJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.LlmGradingInferenceJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.TeacherCorrectionJpaRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class GradingInferenceRetryServiceTest {
    private static final Instant NOW = Instant.parse("2026-11-02T10:00:00Z");

    private final UUID id = UUID.randomUUID();
    private final LlmGradingInferenceJpaRepository inferences = mock(LlmGradingInferenceJpaRepository.class);
    private final TeacherCorrectionJpaRepository teacherCorrections = mock(TeacherCorrectionJpaRepository.class);
    private final GradingPlanRunItemJpaRepository items = mock(GradingPlanRunItemJpaRepository.class);
    private final GradingAiMetrics metrics = mock(GradingAiMetrics.class);
    private final LlmGradingInferenceEntity row = mock(LlmGradingInferenceEntity.class);
    private GradingInferenceRetryService service;

    @BeforeEach
    void setUp() {
        service = new GradingInferenceRetryService(inferences, teacherCorrections,
                new GradingRetryProperties(5, java.util.List.of(Duration.ofSeconds(30), Duration.ofMinutes(2),
                        Duration.ofMinutes(5), Duration.ofMinutes(15))),
                Clock.fixed(NOW, ZoneOffset.UTC), items, metrics,
                new ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingPlanAiRecoveryProperties(Duration.ofMinutes(10),
                        Duration.ofMinutes(30), java.util.List.of(Duration.ofHours(1), Duration.ofHours(3),
                                Duration.ofHours(6), Duration.ofHours(24))));
        when(items.findStateByOperationId(id)).thenReturn(Optional.of(GradingPlanItemResult.State.WAITING_EXTERNAL));
        when(inferences.findByIdForUpdate(id)).thenReturn(Optional.of(row));
        when(row.getPlanOperationId()).thenReturn(id);
        when(row.getState()).thenReturn(GradingInferenceState.REJECTED);
        when(row.getOutcomeCode()).thenReturn("INVALID_RESPONSE");
        when(row.getAttemptNo()).thenReturn(1);
        when(row.getAttemptId()).thenReturn("attempt");
    }

    @ParameterizedTest
    @ValueSource(strings = {"INVALID_RESPONSE", "PROVIDER_ERROR", "PEER_FAILED", "SCHEMA_INVALID", "OUTPUT_TRUNCATED",
            "OUTCOME_UNKNOWN", "REVIEW_FAILED", "FEEDBACK_REJECTED", "AI_UNAVAILABLE"})
    void aRejectionThatCanChangeIsPreparedForTheNextAttemptAfterTheFirstWait(String code) {
        when(row.getOutcomeCode()).thenReturn(code);

        assertThat(service.scheduleRetry(id)).isTrue();

        verify(row).resetForRetry(NOW, NOW.plusSeconds(30));
        verify(metrics).retried(code);
    }

    @Test
    void aCompletedAttemptWhoseReviewFailedIsRejectedAndSentAgain() {
        when(row.getState()).thenReturn(GradingInferenceState.COMPLETED, GradingInferenceState.REJECTED);
        when(row.getOutcomeCode()).thenReturn("REVIEW_FAILED");

        assertThat(service.retryAfterCompleted(id, "REVIEW_FAILED", null)).isTrue();

        verify(row).rejectCompleted("REVIEW_FAILED", null, NOW);
        verify(row).resetForRetry(NOW, NOW.plusSeconds(30));
        verify(metrics).retried("REVIEW_FAILED");
    }

    @Test
    void aRejectedFeedbackIsCountedWithItsViolation() {
        when(row.getState()).thenReturn(GradingInferenceState.COMPLETED, GradingInferenceState.REJECTED);
        when(row.getOutcomeCode()).thenReturn("FEEDBACK_REJECTED");
        when(row.getRepairNote()).thenReturn("review: SOLUTION");

        assertThat(service.retryAfterCompleted(id, "FEEDBACK_REJECTED", "review: SOLUTION")).isTrue();

        verify(row).rejectCompleted("FEEDBACK_REJECTED", "review: SOLUTION", NOW);
        verify(metrics).feedbackCorrected("SOLUTION");
    }

    @Test
    void aCompletedAttemptOfAnItemAlreadyDecidedIsLeftUntouched() {
        when(row.getState()).thenReturn(GradingInferenceState.COMPLETED);
        when(items.findStateByOperationId(id)).thenReturn(Optional.of(GradingPlanItemResult.State.EVALUATED));

        assertThat(service.retryAfterCompleted(id, "REVIEW_FAILED", null)).isTrue();

        verify(row, never()).rejectCompleted(any(), any(), any());
        verify(row, never()).resetForRetry(any(), any());
    }

    @Test
    void aTeacherCorrectionKeepsACompletedAttemptFromBeingRejected() {
        when(row.getState()).thenReturn(GradingInferenceState.COMPLETED);
        when(teacherCorrections.existsByAttemptId("attempt")).thenReturn(true);

        service.retryAfterCompleted(id, "REVIEW_FAILED", null);

        verify(row, never()).rejectCompleted(any(), any(), any());
    }

    @Test
    void aCompletedAttemptWithoutBudgetLeftIsRejectedAndTheCallerEndsTheOperation() {
        when(row.getState()).thenReturn(GradingInferenceState.COMPLETED, GradingInferenceState.REJECTED);
        when(row.getOutcomeCode()).thenReturn("REVIEW_FAILED");
        when(row.getAttemptNo()).thenReturn(5);

        assertThat(service.retryAfterCompleted(id, "REVIEW_FAILED", null)).isFalse();

        verify(row).rejectCompleted("REVIEW_FAILED", null, NOW);
        verify(row, never()).resetForRetry(any(), any());
    }

    @Test
    void aTruncatedAnswerIsRetried() {
        when(row.getOutcomeCode()).thenReturn("OUTPUT_TRUNCATED");

        assertThat(service.scheduleRetry(id)).isTrue();

        verify(row).resetForRetry(NOW, NOW.plusSeconds(30));
    }

    @Test
    void fiveCallsInTotalWithAGrowingWait() {
        var expectedWaits = java.util.List.of(Duration.ofSeconds(30), Duration.ofMinutes(2), Duration.ofMinutes(5),
                Duration.ofMinutes(15));
        for (int failed = 1; failed <= 4; failed++) {
            when(row.getAttemptNo()).thenReturn(failed);
            assertThat(service.scheduleRetry(id)).isTrue();
            verify(row).resetForRetry(NOW, NOW.plus(expectedWaits.get(failed - 1)));
        }
        when(row.getAttemptNo()).thenReturn(5);
        assertThat(service.scheduleRetry(id)).isFalse();
        verify(row, org.mockito.Mockito.times(4)).resetForRetry(any(), any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"REVIEW_REQUIRED", "EVALUATED", "CANCELLED", "NOT_APPLICABLE", "RUNNING"})
    void aRejectedInferenceOfAnItemAlreadyInReviewIsNotSentAgain(String state) {
        when(items.findStateByOperationId(id)).thenReturn(Optional.of(GradingPlanItemResult.State.valueOf(state)));

        assertThat(service.scheduleRetry(id)).isFalse();

        verify(row, never()).resetForRetry(any(), any());
        verify(metrics, never()).retried(any());
    }

    @Test
    void aRetryWaitItemIsStillSentAgainAndAMissingItemIsNot() {
        when(items.findStateByOperationId(id)).thenReturn(Optional.of(GradingPlanItemResult.State.RETRY_WAIT));
        assertThat(service.scheduleRetry(id)).isTrue();

        when(items.findStateByOperationId(id)).thenReturn(Optional.empty());
        assertThat(service.scheduleRetry(id)).isFalse();
    }

    @Test
    void theSecondRejectedAttemptWaitsLongerBeforeTheThird() {
        when(row.getAttemptNo()).thenReturn(2);

        assertThat(service.scheduleRetry(id)).isTrue();

        verify(row).resetForRetry(NOW, NOW.plus(Duration.ofMinutes(2)));
    }

    @Test
    void theFifthRejectedAttemptSpendsTheBudgetAndTheCallerEndsTheOperation() {
        when(row.getAttemptNo()).thenReturn(5);

        assertThat(service.scheduleRetry(id)).isFalse();

        verify(row, never()).resetForRetry(any(), any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"PEER_CANCELLED", "REQUEST_TOO_LARGE", "NOT_A_KNOWN_CODE"})
    void aDeterministicOrUnknownCauseIsNeverRetried(String code) {
        when(row.getOutcomeCode()).thenReturn(code);

        assertThat(service.scheduleRetry(id)).isFalse();

        verify(row, never()).resetForRetry(any(), any());
    }

    @Test
    void anOperationNoAiCouldRunIsNeverRetriedAndGoesToTheTeacher() {
        when(row.getOutcomeCode()).thenReturn("AI_UNAVAILABLE_MANUAL");

        assertThat(service.scheduleRetry(id)).isFalse();

        verify(row, never()).resetForRetry(any(), any());
    }

    @Test
    void aMissingCodeIsNeverRetried() {
        when(row.getOutcomeCode()).thenReturn(null);

        assertThat(service.scheduleRetry(id)).isFalse();
    }

    @Test
    void aLegacyInferenceIsNeverRetried() {
        when(row.getPlanOperationId()).thenReturn(null);

        assertThat(service.scheduleRetry(id)).isFalse();

        verify(row, never()).resetForRetry(any(), any());
    }

    @Test
    void aMissingRowIsNotRetried() {
        when(inferences.findByIdForUpdate(id)).thenReturn(Optional.empty());

        assertThat(service.scheduleRetry(id)).isFalse();
    }

    @Test
    void aTeacherCorrectionStopsTheRetry() {
        when(teacherCorrections.existsByAttemptId("attempt")).thenReturn(true);

        assertThat(service.scheduleRetry(id)).isFalse();

        verify(row, never()).resetForRetry(any(), any());
    }

    @Test
    void anErasedPayloadOrAFinalCorrectionStopsTheRetry() {
        when(row.getPayloadErasedAt()).thenReturn(NOW);
        assertThat(service.scheduleRetry(id)).isFalse();

        when(row.getPayloadErasedAt()).thenReturn(null);
        when(row.getCorrectionFinalizedAt()).thenReturn(NOW);
        assertThat(service.scheduleRetry(id)).isFalse();

        verify(row, never()).resetForRetry(any(), any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"PREPARED", "DISPATCHING", "UNKNOWN", "COMPLETED"})
    void aRowAnotherWorkerAlreadyMovedIsHandledAndNeverSentToReview(String state) {
        when(row.getState()).thenReturn(GradingInferenceState.valueOf(state));

        assertThat(service.scheduleRetry(id)).isTrue();

        verify(row, never()).resetForRetry(any(), any());
    }

    @Test
    void aCancelledRowIsNotHandledByTheRetry() {
        when(row.getState()).thenReturn(GradingInferenceState.CANCELLED);

        assertThat(service.scheduleRetry(id)).isFalse();
    }

    @Test
    void aSchemaInvalidAnswerIsRetriedWithinTheBudgetAndThenEndsInReviewInsteadOfLooping() {
        when(row.getOutcomeCode()).thenReturn("SCHEMA_INVALID");
        when(row.getAttemptNo()).thenReturn(2);
        assertThat(service.scheduleRetry(id)).isTrue();
        verify(row).resetForRetry(NOW, NOW.plus(Duration.ofMinutes(2)));

        when(row.getAttemptNo()).thenReturn(5);
        assertThat(service.scheduleRetry(id)).isFalse();
        verify(row, org.mockito.Mockito.times(1)).resetForRetry(any(), any());
    }

    private void inReviewWithSpentAttempts(String outcome) {
        when(items.findStateByOperationId(id)).thenReturn(Optional.of(GradingPlanItemResult.State.AI_PENDING));
        when(row.getAttemptNo()).thenReturn(9);
        when(row.getOutcomeCode()).thenReturn(outcome);
    }

    @Test
    void theAutomaticBoundStopsABackgroundRetryButATeacherRequestBypassesIt() {
        inReviewWithSpentAttempts("PROVIDER_ERROR");

        assertThat(service.scheduleBackgroundRetry(id, NOW, false)).isFalse();
        verify(row, never()).resetForRetry(any(), any());

        assertThat(service.scheduleBackgroundRetry(id, NOW, true)).isTrue();
        verify(row).resetForRetry(NOW, NOW);
    }

    @Test
    void aTeacherRetryNeverOverridesATeacherCorrection() {
        inReviewWithSpentAttempts("PROVIDER_ERROR");
        when(teacherCorrections.existsByAttemptId("attempt")).thenReturn(true);

        assertThat(service.scheduleBackgroundRetry(id, NOW, true)).isFalse();

        verify(row, never()).resetForRetry(any(), any());
    }

    @Test
    void aTeacherRetryNeverSendsAnErasedPayloadAFinalCorrectionOrAnOversizedRequest() {
        inReviewWithSpentAttempts("PROVIDER_ERROR");
        when(row.getPayloadErasedAt()).thenReturn(NOW);
        assertThat(service.scheduleBackgroundRetry(id, NOW, true)).isFalse();

        when(row.getPayloadErasedAt()).thenReturn(null);
        when(row.getCorrectionFinalizedAt()).thenReturn(NOW);
        assertThat(service.scheduleBackgroundRetry(id, NOW, true)).isFalse();

        when(row.getCorrectionFinalizedAt()).thenReturn(null);
        when(row.getOutcomeCode()).thenReturn("REQUEST_TOO_LARGE");
        assertThat(service.scheduleBackgroundRetry(id, NOW, true)).isFalse();

        verify(row, never()).resetForRetry(any(), any());
    }

    @Test
    void anItemNoAiCouldRunIsSentAgainOnlyWhenATeacherAsks() {
        inReviewWithSpentAttempts(GradingPlanRunService.ReviewReason.AI_UNAVAILABLE_MANUAL);
        when(row.getAttemptNo()).thenReturn(1);

        assertThat(service.scheduleBackgroundRetry(id, NOW, false)).isFalse();
        assertThat(service.scheduleBackgroundRetry(id, NOW, true)).isTrue();
    }
}
