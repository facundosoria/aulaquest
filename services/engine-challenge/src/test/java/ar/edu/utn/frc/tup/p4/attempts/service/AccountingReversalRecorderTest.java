package ar.edu.utn.frc.tup.p4.attempts.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptReversalStatus;
import ar.edu.utn.frc.tup.p4.shared.events.ChallengeEventTypes;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptReversalEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptReversalRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.OutboxEventRepository;
import java.util.Optional;
import java.util.UUID;
import java.time.Clock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/** Verifies reversal outcome recording, correlation guards and idempotency. */
@ExtendWith(MockitoExtension.class)
class AccountingReversalRecorderTest {

    @Mock
    private AttemptReversalRepository reversals;

    @Mock
    private OutboxEventRepository outboxEvents;

    @Mock
    private AttemptRepository attempts;

    private AccountingReversalRecorder recorder;

    private final UUID eventId = UUID.randomUUID();
    private final UUID correlationId = UUID.randomUUID();
    private final UUID attemptId = UUID.randomUUID();
    private final UUID studentId = UUID.randomUUID();
    private final UUID courseId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        recorder = new AccountingReversalRecorder(reversals, outboxEvents, attempts, Clock.systemUTC());
    }

    @Test
    @DisplayName("Applied outcome resolves the pending reversal and keeps the Accounting event id")
    void appliedOutcomeResolvesTheReversal() {
        AttemptReversalEntity recorded = stubCorrelatedReversal(AttemptReversalStatus.PENDING);
        stubMatchingAttempt();

        recorder.recordApplied(eventId, correlationId, attemptId, studentId, courseId);

        assertThat(recorded.getStatus()).isEqualTo(AttemptReversalStatus.APPLIED);
        assertThat(recorded.getResponseEventId()).isEqualTo(eventId);
        assertThat(recorded.getResolvedAt()).isNotNull();
        assertThat(recorded.getRejectionReason()).isNull();
        verify(reversals).save(recorded);
    }

    @Test
    @DisplayName("Rejected outcome stores the Accounting reason code")
    void rejectedOutcomeStoresTheReason() {
        AttemptReversalEntity recorded = stubCorrelatedReversal(AttemptReversalStatus.PENDING);
        stubMatchingAttempt();

        recorder.recordRejected(eventId, correlationId, attemptId, studentId, courseId,
                "REVERSAL_BLOCKED_BY_PENDING_HOLDS");

        assertThat(recorded.getStatus()).isEqualTo(AttemptReversalStatus.REJECTED);
        assertThat(recorded.getRejectionReason()).isEqualTo("REVERSAL_BLOCKED_BY_PENDING_HOLDS");
        verify(reversals).save(recorded);
    }

    @Test
    @DisplayName("A blank reason is refused because Accounting always sends one")
    void blankReasonIsRefused() {
        assertThatThrownBy(() -> recorder.recordRejected(
                eventId, correlationId, attemptId, studentId, courseId, "  "))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Reversal rejection reason cannot be blank");
        verify(reversals, never()).save(any());
    }

    @Test
    @DisplayName("A reason longer than the column is refused")
    void oversizedReasonIsRefused() {
        assertThatThrownBy(() -> recorder.recordRejected(
                eventId, correlationId, attemptId, studentId, courseId, "x".repeat(65)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Reversal rejection reason exceeds 64 characters");
    }

    @Test
    @DisplayName("Null identities are refused")
    void nullIdentitiesAreRefused() {
        assertThatThrownBy(() -> recorder.recordApplied(null, correlationId, attemptId, studentId, courseId))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Reversal identities cannot be null");
    }

    @Test
    @DisplayName("An unknown correlation reference is refused")
    void unknownCorrelationIsRefused() {
        when(outboxEvents.findById(correlationId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> recorder.recordApplied(eventId, correlationId, attemptId, studentId, courseId))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Unknown reversal reference: " + correlationId);
    }

    @Test
    @DisplayName("A correlation pointing at another event type is refused")
    void wrongEventTypeIsRefused() {
        OutboxEventEntity otherEvent = OutboxEventEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(correlationId)
                .eventType(ChallengeEventTypes.ATTEMPT_EXPIRED)
                .aggregateId(attemptId)
                .build();
        when(outboxEvents.findById(correlationId)).thenReturn(Optional.of(otherEvent));

        assertThatThrownBy(() -> recorder.recordApplied(eventId, correlationId, attemptId, studentId, courseId))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Not a reversal event: " + ChallengeEventTypes.ATTEMPT_EXPIRED);
    }

    @Test
    @DisplayName("A correlation for another attempt is refused")
    void correlationForAnotherAttemptIsRefused() {
        OutboxEventEntity reversalEvent = OutboxEventEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(correlationId)
                .eventType(ChallengeEventTypes.CHALLENGE_REVERSED)
                .aggregateId(UUID.randomUUID())
                .build();
        when(outboxEvents.findById(correlationId)).thenReturn(Optional.of(reversalEvent));

        assertThatThrownBy(() -> recorder.recordApplied(eventId, correlationId, attemptId, studentId, courseId))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Reversal attempt does not match the reversal event");
    }

    @Test
    @DisplayName("A correlation without a recorded reversal request is refused")
    void missingReversalRequestIsRefused() {
        stubReversalEvent();
        when(reversals.findByIdForUpdate(correlationId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> recorder.recordApplied(eventId, correlationId, attemptId, studentId, courseId))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("No reversal request for: " + correlationId);
    }

    @Test
    @DisplayName("A student or course that does not match the attempt is refused")
    void mismatchingStudentIsRefused() {
        stubCorrelatedReversal(AttemptReversalStatus.PENDING);
        when(attempts.findById(attemptId)).thenReturn(Optional.of(AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .studentId(UUID.randomUUID())
                .courseId(courseId)
                .build()));

        assertThatThrownBy(() -> recorder.recordApplied(eventId, correlationId, attemptId, studentId, courseId))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Reversal student or course does not match the attempt");
    }

    @Test
    @DisplayName("An outcome that already resolved the reversal is ignored")
    void resolvedReversalIgnoresANewOutcome() {
        stubCorrelatedReversal(AttemptReversalStatus.APPLIED);
        stubMatchingAttempt();

        recorder.recordApplied(eventId, correlationId, attemptId, studentId, courseId);

        verify(reversals, never()).save(any());
    }

    @Test
    @DisplayName("Applied outcome persists result_revision, life_delta, net_life_delta and life_reason")
    void appliedOutcomePersistsLifeOutcomeMetadata() {
        AttemptReversalEntity recorded = stubCorrelatedReversal(AttemptReversalStatus.PENDING);
        recorded.setResultRevision(1);
        stubMatchingAttempt();

        recorder.recordApplied(eventId, correlationId, attemptId, studentId, courseId,
                AccountingReversalRecorder.ReversalOutcomeDetails.applied(0, 1, 0, "REVERSED"));

        assertThat(recorded.getStatus()).isEqualTo(AttemptReversalStatus.APPLIED);
        assertThat(recorded.getResultRevision()).isEqualTo(1);
        assertThat(recorded.getLifeDelta()).isEqualTo(1);
        assertThat(recorded.getNetLifeDelta()).isZero();
        assertThat(recorded.getLifeReason()).isEqualTo("REVERSED");
        verify(reversals).save(recorded);
    }

    @Test
    @DisplayName("Applied outcome refuses mismatching result_revision")
    void appliedOutcomeRefusesMismatchingResultRevision() {
        AttemptReversalEntity recorded = stubCorrelatedReversal(AttemptReversalStatus.PENDING);
        recorded.setResultRevision(1);
        stubMatchingAttempt();

        assertThatThrownBy(() -> recorder.recordApplied(
                eventId, correlationId, attemptId, studentId, courseId,
                AccountingReversalRecorder.ReversalOutcomeDetails.applied(2, 1, 0, "REVERSED")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Reversal result_revision does not match attempt revision");
        verify(reversals, never()).save(any());
    }

    @Test
    @DisplayName("Idempotent replay with matching responseEventId returns without saving")
    void idempotentReplayWithMatchingResponseEventId() {
        AttemptReversalEntity recorded = stubCorrelatedReversal(AttemptReversalStatus.APPLIED);
        recorded.setResponseEventId(eventId);
        stubMatchingAttempt();

        recorder.recordApplied(eventId, correlationId, attemptId, studentId, courseId, null);

        verify(reversals, never()).save(any());
    }

    @Test
    @DisplayName("Refuses reversal whose persisted attemptId differs from payload")
    void refusesReversalAttemptMismatch() {
        stubReversalEvent();
        AttemptReversalEntity recorded = new AttemptReversalEntity();
        recorded.setEventId(correlationId);
        recorded.setAttemptId(UUID.randomUUID());
        recorded.setStatus(AttemptReversalStatus.PENDING);
        when(reversals.findByIdForUpdate(correlationId)).thenReturn(Optional.of(recorded));

        assertThatThrownBy(() -> recorder.recordApplied(eventId, correlationId, attemptId, studentId, courseId))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Reversal attempt does not match the recorded request");
    }

    @Test
    @DisplayName("Resolved reversal ignores conflicting status or duplicate rejection and rejects delta conflict")
    void resolvedReversalHandlesConflictingStatusRejectedAndContradictoryDelta() {
        AttemptReversalEntity applied = stubCorrelatedReversal(AttemptReversalStatus.APPLIED);
        applied.setNetLifeDelta(1);
        applied.setOutcomeVersion(2);
        stubMatchingAttempt();

        recorder.recordRejected(eventId, correlationId, attemptId, studentId, courseId, "LATE_REJECT");
        verify(reversals, never()).save(any());

        assertThatThrownBy(() -> recorder.recordApplied(
                eventId, correlationId, attemptId, studentId, courseId,
                AccountingReversalRecorder.ReversalOutcomeDetails.applied(0, 0, 0, "CONFLICT", 2)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Contradictory net_life_delta");

        assertThatThrownBy(() -> recorder.recordApplied(
                eventId, correlationId, attemptId, studentId, courseId,
                AccountingReversalRecorder.ReversalOutcomeDetails.applied(0, 1, 1, "STALE", 1)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Stale outcome_version");

        AttemptReversalEntity rejected = stubCorrelatedReversal(AttemptReversalStatus.REJECTED);
        rejected.setResponseEventId(UUID.randomUUID());
        recorder.recordRejected(eventId, correlationId, attemptId, studentId, courseId, "DUPLICATE_REJECT");
        verify(reversals, never()).save(any());
    }

    @Test
    @DisplayName("Validates outcome details bounds and persists outcomeVersion on pending reversal")
    void validatesOutcomeDetailsBoundsAndPersistsOutcomeVersion() {
        assertThatThrownBy(() -> recorder.recordApplied(
                eventId, correlationId, attemptId, studentId, courseId,
                AccountingReversalRecorder.ReversalOutcomeDetails.applied(-1, 1, 0, "REVERSED", 1)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Reversal result_revision cannot be negative");

        assertThatThrownBy(() -> recorder.recordApplied(
                eventId, correlationId, attemptId, studentId, courseId,
                AccountingReversalRecorder.ReversalOutcomeDetails.applied(0, 1, 0, "REVERSED", 0)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Reversal outcome_version must be positive");

        assertThatThrownBy(() -> recorder.recordApplied(
                eventId, correlationId, attemptId, studentId, courseId,
                AccountingReversalRecorder.ReversalOutcomeDetails.applied(0, 1, 0, "  ", 1)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Reversal life_reason cannot be blank");

        assertThatThrownBy(() -> recorder.recordApplied(
                eventId, correlationId, attemptId, studentId, courseId,
                AccountingReversalRecorder.ReversalOutcomeDetails.applied(0, 1, 0, "x".repeat(65), 1)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Reversal life_reason exceeds 64 characters");

        AttemptReversalEntity recorded = stubCorrelatedReversal(AttemptReversalStatus.PENDING);
        stubMatchingAttempt();

        recorder.recordApplied(eventId, correlationId, attemptId, studentId, courseId,
                AccountingReversalRecorder.ReversalOutcomeDetails.applied(0, 1, 0, "REVERSED", 3));

        assertThat(recorded.getOutcomeVersion()).isEqualTo(3);
        verify(reversals).save(recorded);
    }

    private void stubReversalEvent() {
        OutboxEventEntity reversalEvent = OutboxEventEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(correlationId)
                .eventType(ChallengeEventTypes.CHALLENGE_REVERSED)
                .aggregateId(attemptId)
                .build();
        when(outboxEvents.findById(correlationId)).thenReturn(Optional.of(reversalEvent));
    }

    private AttemptReversalEntity stubCorrelatedReversal(AttemptReversalStatus status) {
        stubReversalEvent();
        AttemptReversalEntity recorded = new AttemptReversalEntity();
        recorded.setEventId(correlationId);
        recorded.setAttemptId(attemptId);
        recorded.setStatus(status);
        when(reversals.findByIdForUpdate(correlationId)).thenReturn(Optional.of(recorded));
        return recorded;
    }

    private void stubMatchingAttempt() {
        when(attempts.findById(attemptId)).thenReturn(Optional.of(AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .studentId(studentId)
                .courseId(courseId)
                .build()));
    }
}
