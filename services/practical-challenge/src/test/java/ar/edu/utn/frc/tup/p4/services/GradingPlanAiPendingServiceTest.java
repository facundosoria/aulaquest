package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingInferenceState;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingPlanAiRecoveryProperties;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanItemResult;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.LlmGradingInferenceEntity;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradingPlanRunItemJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.LlmGradingInferenceJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.TeacherCorrectionJpaRepository;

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
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class GradingPlanAiPendingServiceTest {

    private final Instant delivered = Instant.parse("2026-11-04T10:00:00Z");
    private final UUID operation = UUID.randomUUID();
    private final UUID organization = UUID.randomUUID();
    private final GradingPlanRunItemJpaRepository items = mock(GradingPlanRunItemJpaRepository.class);
    private final LlmGradingInferenceJpaRepository inferences = mock(LlmGradingInferenceJpaRepository.class);
    private final TeacherCorrectionJpaRepository teacherCorrections = mock(TeacherCorrectionJpaRepository.class);
    private final AttemptJpaRepository attempts = mock(AttemptJpaRepository.class);
    private final AttemptReadAccessPolicy accessPolicy = mock(AttemptReadAccessPolicy.class);
    private final GradingPlanLlmAcceptanceService components = mock(GradingPlanLlmAcceptanceService.class);
    private final GradingPlanRunService coordinator = mock(GradingPlanRunService.class);
    private final GradingInferenceRetryService retries = mock(GradingInferenceRetryService.class);
    private final GradingInferenceResendService resends = mock(GradingInferenceResendService.class);
    private final LlmGradingInferenceEntity inference = mock(LlmGradingInferenceEntity.class);
    private GradingPlanAiRecoveryProperties recovery;
    private Instant now;

    @BeforeEach
    void setUp() {
        recovery = new GradingPlanAiRecoveryProperties(Duration.ofMinutes(10), Duration.ofMinutes(30),
                List.of(Duration.ofHours(1), Duration.ofHours(3), Duration.ofHours(6), Duration.ofHours(24)));
        when(items.findDueAiPending(any(), any(Pageable.class))).thenReturn(List.of(operation));
        when(items.findDeliveredAt(operation)).thenReturn(Optional.of(delivered));
        when(items.findStateByOperationId(operation)).thenReturn(Optional.of(GradingPlanItemResult.State.AI_PENDING));
        when(inferences.findById(operation)).thenReturn(Optional.of(inference));
        when(inference.getAttemptId()).thenReturn("attempt-1");
        when(inference.getAttemptNo()).thenReturn(5);
        when(inference.getCreatedAt()).thenReturn(delivered);
        when(attempts.findById("attempt-1")).thenReturn(Optional.of(
                AttemptEntity.builder().id("attempt-1").organizationId(organization).build()));
    }

    private GradingPlanAiPendingService service(Instant at) {
        now = at;
        return new GradingPlanAiPendingService(items, inferences, teacherCorrections, attempts, accessPolicy, components,
                coordinator, retries, resends, recovery, Clock.fixed(at, ZoneOffset.UTC));
    }

    private void failedAttemptStartedAt(Instant started) {
        when(inference.getState()).thenReturn(GradingInferenceState.REJECTED);
        when(inference.getOutcomeCode()).thenReturn("PROVIDER_ERROR");
        when(inference.currentAttemptStartedAt()).thenReturn(started);
    }

    @Test
    void aPendingItemIsSentAgainAtItsNextBackgroundDelay() {
        failedAttemptStartedAt(delivered.plus(Duration.ofMinutes(30)));
        var service = service(delivered.plus(Duration.ofHours(1)));
        when(retries.scheduleBackgroundRetry(operation, now, false)).thenReturn(true);
        when(coordinator.awaitAi(operation, delivered.plus(Duration.ofHours(3)))).thenReturn(true);

        assertThat(service.tick(now, 25)).isEqualTo(1);

        verify(retries).scheduleBackgroundRetry(operation, now, false);
        verify(coordinator).awaitAi(operation, delivered.plus(Duration.ofHours(3)));
        verify(coordinator, never()).reviewPendingAi(any(), any());
    }

    @Test
    void anAttemptThatStillHasTimeToAnswerIsNotSentAgain() {
        when(inference.getState()).thenReturn(GradingInferenceState.UNKNOWN);
        when(inference.currentAttemptStartedAt()).thenReturn(delivered.plus(Duration.ofMinutes(50)));
        var service = service(delivered.plus(Duration.ofHours(1)));
        when(coordinator.awaitAi(operation, delivered.plus(Duration.ofMinutes(80)))).thenReturn(true);

        assertThat(service.tick(now, 25)).isEqualTo(1);

        verify(retries, never()).scheduleBackgroundRetry(any(), any(), anyBoolean());
    }

    @Test
    void aCompletedPendingItemIsAcceptedThroughTheOrdinaryAcceptance() {
        when(inference.getState()).thenReturn(GradingInferenceState.COMPLETED);
        var service = service(delivered.plus(Duration.ofHours(1)));
        when(components.accept(operation)).thenReturn(true);

        assertThat(service.tick(now, 25)).isEqualTo(1);

        verify(components).accept(operation);
        verify(retries, never()).scheduleBackgroundRetry(any(), any(), anyBoolean());
    }

    @Test
    void aTeacherCorrectionStopsTheBackgroundRetryAndIsNeverOverwritten() {
        failedAttemptStartedAt(delivered.plus(Duration.ofMinutes(30)));
        when(teacherCorrections.existsByAttemptId("attempt-1")).thenReturn(true);
        var service = service(delivered.plus(Duration.ofHours(1)));
        when(coordinator.cancelPendingAi(operation)).thenReturn(true);

        assertThat(service.tick(now, 25)).isEqualTo(1);

        verify(coordinator).cancelPendingAi(operation);
        verify(retries, never()).scheduleBackgroundRetry(any(), any(), anyBoolean());
        verify(components, never()).accept(any());
    }

    @Test
    void afterThe24HourRetryTheItemWaitsForTheTeacherAndTheGradeStaysProvisional() {
        Instant finalRetry = delivered.plus(Duration.ofHours(24));
        failedAttemptStartedAt(finalRetry);
        var service = service(finalRetry.plus(Duration.ofMinutes(31)));
        when(coordinator.reviewPendingAi(operation, GradingPlanRunService.ReviewReason.INFERENCE_UNAVAILABLE))
                .thenReturn(true);

        assertThat(service.tick(now, 25)).isEqualTo(1);

        verify(coordinator).reviewPendingAi(operation, GradingPlanRunService.ReviewReason.INFERENCE_UNAVAILABLE);
        verify(retries, never()).scheduleBackgroundRetry(any(), any(), anyBoolean());
    }

    @Test
    void theRetryOfThe24HourOffsetIsStillSentOnceAndCheckedAfterTheTimeAnAttemptGets() {
        failedAttemptStartedAt(delivered.plus(Duration.ofHours(6)));
        var service = service(delivered.plus(Duration.ofHours(24)));
        when(retries.scheduleBackgroundRetry(operation, now, false)).thenReturn(true);
        when(coordinator.awaitAi(operation, now.plus(Duration.ofMinutes(30)))).thenReturn(true);

        assertThat(service.tick(now, 25)).isEqualTo(1);

        verify(retries).scheduleBackgroundRetry(operation, now, false);
        verify(coordinator, never()).reviewPendingAi(any(), any());
    }

    @Test
    void eachRowIsProcessedInTheOrganizationOfItsAttempt() {
        UUID orphan = UUID.randomUUID();
        var orphanRow = mock(LlmGradingInferenceEntity.class);
        when(orphanRow.getAttemptId()).thenReturn("attempt-orphan");
        when(items.findDueAiPending(any(), any(Pageable.class))).thenReturn(List.of(orphan, operation));
        when(inferences.findById(orphan)).thenReturn(Optional.of(orphanRow));
        when(attempts.findById("attempt-orphan")).thenReturn(Optional.of(AttemptEntity.builder()
                .id("attempt-orphan").build()));
        failedAttemptStartedAt(delivered.plus(Duration.ofMinutes(30)));
        var service = service(delivered.plus(Duration.ofHours(1)));
        when(retries.scheduleBackgroundRetry(operation, now, false)).thenReturn(true);
        when(coordinator.awaitAi(operation, delivered.plus(Duration.ofHours(3)))).thenReturn(true);

        assertThat(service.tick(now, 25)).as("the row without an organization is left alone").isEqualTo(1);

        verify(attempts).findById("attempt-orphan");
        verify(attempts).findById("attempt-1");
        verify(retries, never()).scheduleBackgroundRetry(orphan, now, false);
        verify(coordinator, never()).cancelPendingAi(orphan);
    }

    private void itemInReview() {
        when(items.findStateByOperationId(operation))
                .thenReturn(Optional.of(GradingPlanItemResult.State.REVIEW_REQUIRED));
    }

    @Test
    void aTeacherRetryOfAnItemInReviewSendsItAgain() {
        failedAttemptStartedAt(delivered.plus(Duration.ofHours(24)));
        itemInReview();
        var service = service(delivered.plus(Duration.ofHours(30)));
        when(coordinator.awaitAi(operation, now.plus(Duration.ofMinutes(30)))).thenReturn(true);
        when(retries.scheduleBackgroundRetry(operation, now, true)).thenReturn(true);

        assertThat(service.tick(now, 25)).isEqualTo(1);

        var order = inOrder(coordinator, retries);
        order.verify(coordinator).awaitAi(operation, now.plus(Duration.ofMinutes(30)));
        order.verify(retries).scheduleBackgroundRetry(operation, now, true);
        verify(coordinator, never()).reviewPendingAi(any(), any());
    }

    @Test
    void aTeacherRetryThatFailsAgainGoesBackToReviewWithoutLooping() {
        // The forced attempt was sent at 30 h and failed: the item is pending again, no longer forced, and the
        // last offset has passed, so the exhaustion rule sends it back to review instead of sending it once more.
        failedAttemptStartedAt(delivered.plus(Duration.ofHours(30)));
        var service = service(delivered.plus(Duration.ofHours(31)));
        when(coordinator.reviewPendingAi(operation, GradingPlanRunService.ReviewReason.INFERENCE_UNAVAILABLE))
                .thenReturn(true);

        assertThat(service.tick(now, 25)).isEqualTo(1);

        verify(coordinator).reviewPendingAi(operation, GradingPlanRunService.ReviewReason.INFERENCE_UNAVAILABLE);
        verify(retries, never()).scheduleBackgroundRetry(any(), any(), anyBoolean());
        verify(coordinator, never()).awaitAi(any(), any());
    }

    @Test
    void aTeacherRetryThatTheRetryServiceRefusesLeavesTheItemInReview() {
        failedAttemptStartedAt(delivered.plus(Duration.ofHours(24)));
        itemInReview();
        var service = service(delivered.plus(Duration.ofHours(30)));
        when(coordinator.awaitAi(operation, now.plus(Duration.ofMinutes(30)))).thenReturn(true);
        when(retries.scheduleBackgroundRetry(operation, now, true)).thenReturn(false);
        when(coordinator.reviewPendingAi(operation, GradingPlanRunService.ReviewReason.ofRejectedInference(
                "PROVIDER_ERROR"))).thenReturn(true);

        assertThat(service.tick(now, 25)).isEqualTo(1);

        verify(coordinator).reviewPendingAi(operation,
                GradingPlanRunService.ReviewReason.ofRejectedInference("PROVIDER_ERROR"));
    }

    @Test
    void aTeacherRetryNeverOverridesATeacherCorrectionOfAnItemInReview() {
        failedAttemptStartedAt(delivered.plus(Duration.ofHours(24)));
        itemInReview();
        when(teacherCorrections.existsByAttemptId("attempt-1")).thenReturn(true);
        var service = service(delivered.plus(Duration.ofHours(30)));
        when(coordinator.cancelPendingAi(operation)).thenReturn(true);

        assertThat(service.tick(now, 25)).isEqualTo(1);

        verify(coordinator).cancelPendingAi(operation);
        verify(coordinator, never()).awaitAi(any(), any());
        verify(retries, never()).scheduleBackgroundRetry(any(), any(), anyBoolean());
    }
}
