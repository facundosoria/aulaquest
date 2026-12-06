package ar.edu.utn.frc.tup.p4.attempts.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.shared.events.ChallengeEventTypes;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptLiquidationConfirmationEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptLiquidationConfirmationRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.OutboxEventRepository;
import java.time.Instant;
import java.time.Clock;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;

/** Unit tests for Accounting settlement confirmation processing, correlation guards and idempotency. */
@ExtendWith(MockitoExtension.class)
@SuppressWarnings("PMD.CommentSize")
class AccountingSettlementRecorderTest {

    @Mock
    private AttemptLiquidationConfirmationRepository confirmations;

    @Mock
    private OutboxEventRepository outboxEvents;

    @Mock
    private AttemptRepository attempts;

    @Mock
    private RectificationPublication rectifications;

    private AccountingSettlementRecorder recorder;

    private final UUID eventId = UUID.randomUUID();
    private final UUID correlationId = UUID.randomUUID();
    private final UUID attemptId = UUID.randomUUID();
    private final UUID studentId = UUID.randomUUID();
    private final UUID courseId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        recorder = new AccountingSettlementRecorder(outboxEvents, attempts, confirmations, Clock.systemUTC(),
                rectifications);
    }

    @Test
    @DisplayName("Throws IllegalArgumentException when eventId is null")
    void throwsWhenEventIdIsNull() {
        assertThatThrownBy(() -> recorder.record(null, correlationId, attemptId, studentId, courseId))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Confirmation identities cannot be null");
    }

    @Test
    @DisplayName("Throws IllegalArgumentException when correlationId is null")
    void throwsWhenCorrelationIdIsNull() {
        assertThatThrownBy(() -> recorder.record(eventId, null, attemptId, studentId, courseId))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Confirmation identities cannot be null");
    }

    @Test
    @DisplayName("Throws IllegalArgumentException when attemptId is null")
    void throwsWhenAttemptIdIsNull() {
        assertThatThrownBy(() -> recorder.record(eventId, correlationId, null, studentId, courseId))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Confirmation identities cannot be null");
    }

    @Test
    @DisplayName("Ignores duplicate event without looking up outbox event or attempt")
    void ignoresDuplicateWhenEventAlreadyExists() {
        when(confirmations.existsById(eventId)).thenReturn(true);

        recorder.record(eventId, correlationId, attemptId, studentId, courseId);

        verify(outboxEvents, never()).findByIdForUpdate(any());
        verify(attempts, never()).findById(any());
        verify(confirmations, never()).save(any());
    }

    @Test
    @DisplayName("Throws IllegalArgumentException when closure outbox event is not found")
    void throwsWhenClosureEventNotFound() {
        when(confirmations.existsById(eventId)).thenReturn(false);
        when(outboxEvents.findByIdForUpdate(correlationId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> recorder.record(eventId, correlationId, attemptId, studentId, courseId))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Unknown closure reference: " + correlationId);
    }

    @Test
    @DisplayName("Throws IllegalArgumentException when outbox event is not a closure event type")
    void throwsWhenOutboxEventIsNotClosureType() {
        OutboxEventEntity nonClosureEvent = OutboxEventEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(correlationId)
                .eventType(ChallengeEventTypes.ATTEMPT_EXPIRED)
                .aggregateId(attemptId)
                .build();

        when(confirmations.existsById(eventId)).thenReturn(false);
        when(outboxEvents.findByIdForUpdate(correlationId)).thenReturn(Optional.of(nonClosureEvent));

        assertThatThrownBy(() -> recorder.record(eventId, correlationId, attemptId, studentId, courseId))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Not a closure event: " + ChallengeEventTypes.ATTEMPT_EXPIRED);
    }

    @Test
    @DisplayName("Throws IllegalArgumentException when closure aggregate does not match confirmation attempt")
    void throwsWhenClosureAggregateDoesNotMatchAttempt() {
        UUID otherAttemptId = UUID.randomUUID();
        OutboxEventEntity closureEvent = OutboxEventEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(correlationId)
                .eventType(ChallengeEventTypes.CHALLENGE_COMPLETED)
                .aggregateId(otherAttemptId)
                .build();

        when(confirmations.existsById(eventId)).thenReturn(false);
        when(outboxEvents.findByIdForUpdate(correlationId)).thenReturn(Optional.of(closureEvent));

        assertThatThrownBy(() -> recorder.record(eventId, correlationId, attemptId, studentId, courseId))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Confirmation attempt does not match the closure event");
    }

    @Test
    @DisplayName("Throws IllegalArgumentException when attempt record is not found")
    void throwsWhenAttemptNotFound() {
        OutboxEventEntity closureEvent = OutboxEventEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(correlationId)
                .eventType(ChallengeEventTypes.CHALLENGE_COMPLETED)
                .aggregateId(attemptId)
                .build();

        when(confirmations.existsById(eventId)).thenReturn(false);
        when(outboxEvents.findByIdForUpdate(correlationId)).thenReturn(Optional.of(closureEvent));
        when(attempts.findById(attemptId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> recorder.record(eventId, correlationId, attemptId, studentId, courseId))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Unknown attempt: " + attemptId);
    }

    @Test
    @DisplayName("Throws IllegalArgumentException when student does not match attempt student")
    void throwsWhenStudentDoesNotMatchAttempt() {
        OutboxEventEntity closureEvent = OutboxEventEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(correlationId)
                .eventType(ChallengeEventTypes.CHALLENGE_COMPLETED)
                .aggregateId(attemptId)
                .build();
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .studentId(UUID.randomUUID())
                .courseId(courseId)
                .build();

        when(confirmations.existsById(eventId)).thenReturn(false);
        when(outboxEvents.findByIdForUpdate(correlationId)).thenReturn(Optional.of(closureEvent));
        when(attempts.findById(attemptId)).thenReturn(Optional.of(attempt));

        assertThatThrownBy(() -> recorder.record(eventId, correlationId, attemptId, studentId, courseId))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Confirmation student or course does not match the attempt");
    }

    @Test
    @DisplayName("Throws IllegalArgumentException when course does not match attempt course")
    void throwsWhenCourseDoesNotMatchAttempt() {
        OutboxEventEntity closureEvent = OutboxEventEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(correlationId)
                .eventType(ChallengeEventTypes.CHALLENGE_COMPLETED)
                .aggregateId(attemptId)
                .build();
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .studentId(studentId)
                .courseId(UUID.randomUUID())
                .build();

        when(confirmations.existsById(eventId)).thenReturn(false);
        when(outboxEvents.findByIdForUpdate(correlationId)).thenReturn(Optional.of(closureEvent));
        when(attempts.findById(attemptId)).thenReturn(Optional.of(attempt));

        assertThatThrownBy(() -> recorder.record(eventId, correlationId, attemptId, studentId, courseId))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Confirmation student or course does not match the attempt");
    }

    @Test
    @DisplayName("Saves confirmation entity when valid for CHALLENGE_COMPLETED closure")
    void savesConfirmationForCompletedClosure() {
        OutboxEventEntity closureEvent = OutboxEventEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(correlationId)
                .eventType(ChallengeEventTypes.CHALLENGE_COMPLETED)
                .aggregateId(attemptId)
                .build();
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .studentId(studentId)
                .courseId(courseId)
                .build();

        when(confirmations.existsById(eventId)).thenReturn(false);
        when(outboxEvents.findByIdForUpdate(correlationId)).thenReturn(Optional.of(closureEvent));
        when(attempts.findById(attemptId)).thenReturn(Optional.of(attempt));

        recorder.record(eventId, correlationId, attemptId, studentId, courseId);

        ArgumentCaptor<AttemptLiquidationConfirmationEntity> captor =
                ArgumentCaptor.forClass(AttemptLiquidationConfirmationEntity.class);
        verify(confirmations).insertIfAbsent(captor.capture());

        AttemptLiquidationConfirmationEntity saved = captor.getValue();
        assertThat(saved.getEventId()).isEqualTo(eventId);
        assertThat(saved.getClosureEventId()).isEqualTo(correlationId);
        assertThat(saved.getAttemptId()).isEqualTo(attemptId);
        assertThat(saved.getReceivedAt()).isNotNull();
        // The confirmation publishes, in its own transaction, the adjustments waiting for it.
        verify(rectifications).publishAwaitingSettlement(correlationId);
    }

    @Test
    @DisplayName("Saves confirmation entity when valid for CHALLENGE_ABORTED closure")
    void savesConfirmationForAbortedClosure() {
        OutboxEventEntity closureEvent = OutboxEventEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(correlationId)
                .eventType(ChallengeEventTypes.CHALLENGE_ABORTED)
                .aggregateId(attemptId)
                .build();
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .studentId(studentId)
                .courseId(courseId)
                .build();

        when(confirmations.existsById(eventId)).thenReturn(false);
        when(outboxEvents.findByIdForUpdate(correlationId)).thenReturn(Optional.of(closureEvent));
        when(attempts.findById(attemptId)).thenReturn(Optional.of(attempt));

        recorder.record(eventId, correlationId, attemptId, studentId, courseId);

        ArgumentCaptor<AttemptLiquidationConfirmationEntity> captor =
                ArgumentCaptor.forClass(AttemptLiquidationConfirmationEntity.class);
        verify(confirmations).insertIfAbsent(captor.capture());

        AttemptLiquidationConfirmationEntity saved = captor.getValue();
        assertThat(saved.getEventId()).isEqualTo(eventId);
        assertThat(saved.getClosureEventId()).isEqualTo(correlationId);
        assertThat(saved.getAttemptId()).isEqualTo(attemptId);
        assertThat(saved.getReceivedAt()).isNotNull();
    }

    @Test
    @DisplayName("Rechecks duplicate after obtaining the closure lock")
    void ignoresConcurrentDuplicateWhenExistsByIdIsTrue() {
        OutboxEventEntity closureEvent = OutboxEventEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(correlationId)
                .eventType(ChallengeEventTypes.CHALLENGE_COMPLETED)
                .aggregateId(attemptId)
                .build();
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .studentId(studentId)
                .courseId(courseId)
                .build();

        when(confirmations.existsById(eventId)).thenReturn(false).thenReturn(true);
        when(outboxEvents.findByIdForUpdate(correlationId)).thenReturn(Optional.of(closureEvent));
        when(attempts.findById(attemptId)).thenReturn(Optional.of(attempt));
        recorder.record(eventId, correlationId, attemptId, studentId, courseId);

        verify(confirmations, never()).save(any());
    }

    @Test
    @DisplayName("Rethrows DataIntegrityViolationException when entity does not exist after failure")
    void rethrowsDataIntegrityViolationWhenNotADuplicate() {
        OutboxEventEntity closureEvent = OutboxEventEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(correlationId)
                .eventType(ChallengeEventTypes.CHALLENGE_COMPLETED)
                .aggregateId(attemptId)
                .build();
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .studentId(studentId)
                .courseId(courseId)
                .build();

        when(confirmations.existsById(eventId)).thenReturn(false);
        when(outboxEvents.findByIdForUpdate(correlationId)).thenReturn(Optional.of(closureEvent));
        when(attempts.findById(attemptId)).thenReturn(Optional.of(attempt));
        DataIntegrityViolationException otherError = new DataIntegrityViolationException("foreign key violation");
        when(confirmations.insertIfAbsent(any())).thenThrow(otherError);

        assertThatThrownBy(() -> recorder.record(eventId, correlationId, attemptId, studentId, courseId))
                .isSameAs(otherError);
    }

    @Test
    @DisplayName("Saves life_delta and life_reason when provided and rejects contradictory delta on same closure")
    void savesLifeOutcomeAndRejectsContradictoryDeltaOnSameClosure() {
        OutboxEventEntity closureEvent = OutboxEventEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(correlationId)
                .eventType(ChallengeEventTypes.CHALLENGE_COMPLETED)
                .aggregateId(attemptId)
                .build();
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .studentId(studentId)
                .courseId(courseId)
                .build();

        when(confirmations.existsById(eventId)).thenReturn(false);
        when(outboxEvents.findByIdForUpdate(correlationId)).thenReturn(Optional.of(closureEvent));
        when(attempts.findById(attemptId)).thenReturn(Optional.of(attempt));
        when(confirmations.findByClosureEventIdOrderByReceivedAtDesc(correlationId)).thenReturn(List.of());

        recorder.record(eventId, correlationId, attemptId, studentId, courseId, -1, "LIFE_CONSUMED");

        ArgumentCaptor<AttemptLiquidationConfirmationEntity> captor =
                ArgumentCaptor.forClass(AttemptLiquidationConfirmationEntity.class);
        verify(confirmations).insertIfAbsent(captor.capture());
        assertThat(captor.getValue().getLifeDelta()).isEqualTo(-1);
        assertThat(captor.getValue().getLifeReason()).isEqualTo("LIFE_CONSUMED");

        when(confirmations.findByClosureEventIdOrderByReceivedAtDesc(correlationId))
                .thenReturn(List.of(new AttemptLiquidationConfirmationEntity(
                        eventId, correlationId, attemptId, Instant.now(), -1, "LIFE_CONSUMED")));

        assertThatThrownBy(() -> recorder.record(
                UUID.randomUUID(), correlationId, attemptId, studentId, courseId, 0, "SHIELD_PROTECTED"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Contradictory life_delta");
    }

    @Test
    @DisplayName("Validates SettlementOutcomeDetails bounds and handles compatible/stale duplicates and status")
    void validatesOutcomeDetailsAndHandlesDuplicatesAndSettlementStatus() {
        assertThatThrownBy(() -> recorder.record(
                eventId, correlationId, attemptId, studentId, courseId,
                new AccountingSettlementRecorder.SettlementOutcomeDetails(-1, "OK", 0, "SETTLED")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Settlement outcome_version must be positive");

        assertThatThrownBy(() -> recorder.record(
                eventId, correlationId, attemptId, studentId, courseId,
                new AccountingSettlementRecorder.SettlementOutcomeDetails(-1, "  ", 1, "SETTLED")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Settlement life_reason cannot be blank");

        assertThatThrownBy(() -> recorder.record(
                eventId, correlationId, attemptId, studentId, courseId,
                new AccountingSettlementRecorder.SettlementOutcomeDetails(-1, "x".repeat(65), 1, "SETTLED")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Settlement life_reason exceeds 64 characters");

        OutboxEventEntity completedEvent = OutboxEventEntity.builder()
                .organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(correlationId)
                .eventType(ChallengeEventTypes.CHALLENGE_COMPLETED)
                .aggregateId(attemptId)
                .build();
        AttemptEntity attempt = AttemptEntity.builder()
                .organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .studentId(studentId)
                .courseId(courseId)
                .build();
        when(confirmations.existsById(any())).thenReturn(false);
        when(outboxEvents.findByIdForUpdate(correlationId)).thenReturn(Optional.of(completedEvent));
        when(attempts.findById(attemptId)).thenReturn(Optional.of(attempt));

        assertThatThrownBy(() -> recorder.record(
                eventId, correlationId, attemptId, studentId, courseId,
                new AccountingSettlementRecorder.SettlementOutcomeDetails(-1, "LIFE_CONSUMED", 1, "ABORTED")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Settlement status does not match closure event");

        AttemptLiquidationConfirmationEntity existing = new AttemptLiquidationConfirmationEntity(
                UUID.randomUUID(), correlationId, attemptId, Instant.now(), -1, "LIFE_CONSUMED");
        existing.setOutcomeVersion(2);
        when(confirmations.findByClosureEventIdOrderByReceivedAtDesc(correlationId))
                .thenReturn(List.of(existing));

        assertThatThrownBy(() -> recorder.record(
                eventId, correlationId, attemptId, studentId, courseId,
                new AccountingSettlementRecorder.SettlementOutcomeDetails(-1, "LIFE_CONSUMED", 1, "SETTLED")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Stale outcome_version");

        recorder.record(
                eventId, correlationId, attemptId, studentId, courseId,
                new AccountingSettlementRecorder.SettlementOutcomeDetails(-1, "LIFE_CONSUMED", 2, "SETTLED"));
        verify(confirmations, never()).insertIfAbsent(any());

        when(confirmations.findByClosureEventIdOrderByReceivedAtDesc(correlationId)).thenReturn(List.of());
        recorder.record(eventId, correlationId, attemptId, studentId, courseId, null);
        verify(confirmations).insertIfAbsent(any());
    }
}
