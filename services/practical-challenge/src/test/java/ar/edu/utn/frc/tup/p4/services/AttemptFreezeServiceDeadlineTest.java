package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.events.kafka.AttemptFinalizedPayload;
import ar.edu.utn.frc.tup.p4.events.kafka.EventPublisher;
import ar.edu.utn.frc.tup.p4.exceptions.AttemptAlreadyExecutedException;
import ar.edu.utn.frc.tup.p4.exceptions.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.llm.outbox.AttemptClosedOutboxService;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** SES-015: the freeze made by the deadline job goes through the same atomic transition as a submit. */
class AttemptFreezeServiceDeadlineTest {

    private static final String ATTEMPT_ID = "attempt-1";
    private static final Instant FROZEN_AT = Instant.parse("2026-10-09T10:00:00Z");

    private final AttemptJpaRepository attemptRepository = mock(AttemptJpaRepository.class);
    private final EventPublisher eventPublisher = mock(EventPublisher.class);
    private final AttemptClosedOutboxService outbox = mock(AttemptClosedOutboxService.class);
    private final AttemptFreezeService service = new AttemptFreezeService(attemptRepository, eventPublisher, outbox);
    private AttemptEntity attempt;

    @BeforeEach
    void setUp() {
        org.springframework.test.util.ReflectionTestUtils.setField(service, "rubrics", mock(EvaluationRubricService.class));
        attempt = AttemptEntity.builder().id(ATTEMPT_ID).studentId("student-1").build();
        when(attemptRepository.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
    }

    @Test
    void freezesAnInProgressAttemptMarkedAsDeadlineAndPublishesAttemptFinalizedOnce() {
        service.freezeAtDeadline(ATTEMPT_ID, "sha-1", "PROVIDER_HEAD", FROZEN_AT);

        assertThat(attempt.getSubmittedSha()).isEqualTo("sha-1");
        assertThat(attempt.getSubmissionDatetime()).isEqualTo(FROZEN_AT);
        assertThat(attempt.isFrozenByDeadline()).isTrue();
        verify(attemptRepository).save(attempt);
        verify(outbox).enqueue(attempt);
        ArgumentCaptor<AttemptFinalizedPayload> finalized = ArgumentCaptor.forClass(AttemptFinalizedPayload.class);
        verify(eventPublisher).publishAttemptFinalized(finalized.capture());
        assertThat(finalized.getValue().getAttemptId()).isEqualTo(ATTEMPT_ID);
        assertThat(finalized.getValue().getSubmittedAt()).isEqualTo(FROZEN_AT);
        assertThat(finalized.getValue().getSubmittedAt()).isEqualTo(attempt.getSubmissionDatetime());
    }

    @Test
    void aDeadlineFreezeRecordsTheAiUsageProfileAndAFailureThereDoesNotBreakTheClose() {
        var profiles = mock(ar.edu.utn.frc.tup.p4.assessment.evidence.application.AiUsageProfileService.class);
        service.setAiUsageProfiles(profiles);
        org.mockito.Mockito.doThrow(new IllegalStateException("profile failed")).when(profiles)
                .recordAtClose(ATTEMPT_ID);

        service.freezeAtDeadline(ATTEMPT_ID, "sha-1", "PROVIDER_HEAD", FROZEN_AT);

        verify(profiles).recordAtClose(ATTEMPT_ID);
        verify(eventPublisher).publishAttemptFinalized(org.mockito.ArgumentMatchers.any());
        assertThat(attempt.getSubmissionDatetime()).isEqualTo(FROZEN_AT);
    }

    @Test
    void aFreezeWithADeliveryLeavesTheSandboxDispatchPendingInTheSameTransition() {
        service.freezeAtDeadline(ATTEMPT_ID, "sha-1", "PROVIDER_HEAD", FROZEN_AT);

        assertThat(attempt.isDispatchPending()).isTrue();
        verify(attemptRepository).save(attempt);
    }

    @Test
    void aFreezeWithoutADeliveryLeavesNothingToDispatch() {
        service.freezeAtDeadline(ATTEMPT_ID, null, "NO_COMMIT", FROZEN_AT);

        assertThat(attempt.isDispatchPending()).isFalse();
    }

    @Test
    void aFreezeMadeBySubmitWithADeliveryLeavesTheSandboxDispatchPendingInTheSameTransition() {
        service.freeze(ATTEMPT_ID, "sha-1");

        assertThat(attempt.isDispatchPending()).isTrue();
        assertThat(attempt.isFrozenByDeadline()).isFalse();
        verify(attemptRepository).save(attempt);
    }

    @Test
    void aFreezeMadeBySubmitWithoutADeliveryLeavesNothingToDispatch() {
        service.freeze(ATTEMPT_ID, null);

        assertThat(attempt.isDispatchPending()).isFalse();
    }

    @Test
    void anAlreadyFrozenAttemptIsRefusedWithoutAnotherEvent() {
        service.freezeAtDeadline(ATTEMPT_ID, "sha-1", "PROVIDER_HEAD", FROZEN_AT);

        assertThatThrownBy(() -> service.freezeAtDeadline(ATTEMPT_ID, "sha-2", "CACHED_HEAD", FROZEN_AT))
                .isInstanceOf(AttemptAlreadyExecutedException.class);
        verify(eventPublisher, times(1)).publishAttemptFinalized(any());
        assertThat(attempt.getSubmittedSha()).isEqualTo("sha-1");
    }

    @Test
    void anAttemptSubmittedFirstIsNeverRefrozen() {
        attempt.recordSubmission("submitted-sha");

        assertThatThrownBy(() -> service.freezeAtDeadline(ATTEMPT_ID, "sha-2", "PROVIDER_HEAD", FROZEN_AT))
                .isInstanceOf(AttemptAlreadyExecutedException.class);
        verify(eventPublisher, never()).publishAttemptFinalized(any());
        assertThat(attempt.isFrozenByDeadline()).isFalse();
    }

    @Test
    void anUnknownAttemptIsNotFound() {
        when(attemptRepository.findByIdForUpdate("missing")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.freezeAtDeadline("missing", null, "NONE", FROZEN_AT))
                .isInstanceOf(AttemptNotFoundException.class);
    }

    @Test
    void anOutboxFailureNeverRollsBackTheFreeze() {
        doThrow(new IllegalStateException("db hiccup")).when(outbox).enqueue(any());

        service.freezeAtDeadline(ATTEMPT_ID, null, "NONE", FROZEN_AT);

        assertThat(attempt.isFrozenByDeadline()).isTrue();
        assertThat(attempt.getSubmittedSha()).isNull();
        ArgumentCaptor<AttemptFinalizedPayload> finalized = ArgumentCaptor.forClass(AttemptFinalizedPayload.class);
        verify(eventPublisher).publishAttemptFinalized(finalized.capture());
        assertThat(finalized.getValue().getAttemptId()).isEqualTo(ATTEMPT_ID);
        assertThat(finalized.getValue().getSubmittedAt()).isEqualTo(FROZEN_AT);
    }

    @Test
    void closeWithoutDeliveryPublishesNoFinalizedEvent() {
        var profiles = mock(ar.edu.utn.frc.tup.p4.assessment.evidence.application.AiUsageProfileService.class);
        service.setAiUsageProfiles(profiles);

        service.closeWithoutDeliveryAtLimit(ATTEMPT_ID, FROZEN_AT);

        assertThat(attempt.getSubmittedSha()).isNull();
        assertThat(attempt.isFrozenByDeadline()).isTrue();
        assertThat(attempt.isDispatchPending()).isFalse();
        assertThat(attempt.getSubmissionDatetime()).isEqualTo(FROZEN_AT);
        assertThat(attempt.getFreezeHeadSource()).isEqualTo("NO_COMMIT");
        verify(attemptRepository).save(attempt);
        verify(eventPublisher, never()).publishAttemptFinalized(any());
        verifyNoInteractions(outbox, profiles);
    }

    @Test
    void closeWithoutDeliveryOfAnAttemptSubmittedFirstIsRefused() {
        attempt.recordSubmission("submitted-sha");

        assertThatThrownBy(() -> service.closeWithoutDeliveryAtLimit(ATTEMPT_ID, FROZEN_AT))
                .isInstanceOf(AttemptAlreadyExecutedException.class);
        assertThat(attempt.getSubmittedSha()).isEqualTo("submitted-sha");
    }

    @Test
    void aDeadlineFreezeRecordsTheWallClockInstantItWasMadeAt() {
        Instant now = FROZEN_AT.plus(java.time.Duration.ofHours(3));
        service.setClock(java.time.Clock.fixed(now, java.time.ZoneOffset.UTC));

        service.freezeAtDeadline(ATTEMPT_ID, "sha-1", "PROVIDER_HEAD", FROZEN_AT);

        assertThat(attempt.getSubmissionDatetime()).isEqualTo(FROZEN_AT);
        assertThat(attempt.getFrozenRecordedAt()).isEqualTo(now);
    }
}
