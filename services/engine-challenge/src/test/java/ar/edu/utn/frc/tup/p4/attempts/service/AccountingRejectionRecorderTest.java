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
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptLiquidationRejectionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptLiquidationConfirmationRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptLiquidationRejectionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.OutboxEventRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;

/** Unit tests for Accounting liquidation rejection auditing, boundaries and correlation guards. */
@ExtendWith(MockitoExtension.class)
@SuppressWarnings("PMD.CommentSize")
class AccountingRejectionRecorderTest {

    @Mock
    private AttemptLiquidationRejectionRepository rejections;

    @Mock
    private OutboxEventRepository outboxEvents;

    @Mock
    private AttemptRepository attempts;

    @Mock
    private AttemptLiquidationConfirmationRepository confirmations;

    private final Clock clock = Clock.fixed(Instant.parse("2026-11-19T12:00:00Z"), ZoneOffset.UTC);

    private AccountingRejectionRecorder recorder;

    private final UUID eventId = UUID.randomUUID();
    private final UUID correlationId = UUID.randomUUID();
    private final UUID attemptId = UUID.randomUUID();
    private final UUID studentId = UUID.randomUUID();
    private final UUID courseId = UUID.randomUUID();
    private final String reason = "INSUFFICIENT_FUNDS";
    private final String invalidFields = "[\"balance\"]";

    @BeforeEach
    void setUp() {
        recorder = new AccountingRejectionRecorder(rejections, outboxEvents, attempts, confirmations, clock);
    }

    @Test
    @DisplayName("Throws IllegalArgumentException when eventId is null")
    void throwsWhenEventIdIsNull() {
        assertThatThrownBy(() -> recorder.record(null, correlationId, attemptId, studentId, courseId, reason, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Rejection identities cannot be null");
    }

    @Test
    @DisplayName("Throws IllegalArgumentException when correlationId is null")
    void throwsWhenCorrelationIdIsNull() {
        assertThatThrownBy(() -> recorder.record(eventId, null, attemptId, studentId, courseId, reason, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Rejection identities cannot be null");
    }

    @Test
    @DisplayName("Throws IllegalArgumentException when attemptId is null")
    void throwsWhenAttemptIdIsNull() {
        assertThatThrownBy(() -> recorder.record(eventId, correlationId, null, studentId, courseId, reason, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Rejection identities cannot be null");
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   ", "\t\n"})
    @DisplayName("Throws IllegalArgumentException when reason is blank or null")
    void throwsWhenReasonIsBlankOrNull(String blankReason) {
        assertThatThrownBy(() -> recorder.record(eventId, correlationId, attemptId, studentId, courseId, blankReason, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Rejection reason cannot be blank");
    }

    @Test
    @DisplayName("Throws IllegalArgumentException when reason exceeds 64 characters")
    void throwsWhenReasonExceeds64Characters() {
        String longReason = "R".repeat(65);

        assertThatThrownBy(() -> recorder.record(eventId, correlationId, attemptId, studentId, courseId, longReason, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Rejection reason exceeds 64 characters");
    }

    @Test
    @DisplayName("Ignores duplicate event without looking up closure or attempt")
    void ignoresDuplicateWhenEventAlreadyExists() {
        when(rejections.existsById(eventId)).thenReturn(true);

        recorder.record(eventId, correlationId, attemptId, studentId, courseId, reason, invalidFields);

        verify(outboxEvents, never()).findById(any());
        verify(attempts, never()).findById(any());
        verify(rejections, never()).save(any());
    }

    @Test
    @DisplayName("Throws IllegalArgumentException when closure outbox event is not found")
    void throwsWhenClosureEventNotFound() {
        when(rejections.existsById(eventId)).thenReturn(false);
        when(outboxEvents.findById(correlationId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> recorder.record(eventId, correlationId, attemptId, studentId, courseId, reason, null))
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

        when(rejections.existsById(eventId)).thenReturn(false);
        when(outboxEvents.findById(correlationId)).thenReturn(Optional.of(nonClosureEvent));

        assertThatThrownBy(() -> recorder.record(eventId, correlationId, attemptId, studentId, courseId, reason, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Not a closure event: " + ChallengeEventTypes.ATTEMPT_EXPIRED);
    }

    @Test
    @DisplayName("Throws IllegalArgumentException when closure aggregate does not match rejection attempt")
    void throwsWhenClosureAggregateDoesNotMatchAttempt() {
        UUID otherAttemptId = UUID.randomUUID();
        OutboxEventEntity closureEvent = OutboxEventEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(correlationId)
                .eventType(ChallengeEventTypes.CHALLENGE_COMPLETED)
                .aggregateId(otherAttemptId)
                .build();

        when(rejections.existsById(eventId)).thenReturn(false);
        when(outboxEvents.findById(correlationId)).thenReturn(Optional.of(closureEvent));

        assertThatThrownBy(() -> recorder.record(eventId, correlationId, attemptId, studentId, courseId, reason, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Rejection attempt does not match the closure event");
    }

    @Test
    @DisplayName("Throws IllegalArgumentException when attempt record is not found")
    void throwsWhenAttemptNotFound() {
        OutboxEventEntity closureEvent = OutboxEventEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(correlationId)
                .eventType(ChallengeEventTypes.CHALLENGE_COMPLETED)
                .aggregateId(attemptId)
                .build();

        when(rejections.existsById(eventId)).thenReturn(false);
        when(outboxEvents.findById(correlationId)).thenReturn(Optional.of(closureEvent));
        when(attempts.findById(attemptId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> recorder.record(eventId, correlationId, attemptId, studentId, courseId, reason, null))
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

        when(rejections.existsById(eventId)).thenReturn(false);
        when(outboxEvents.findById(correlationId)).thenReturn(Optional.of(closureEvent));
        when(attempts.findById(attemptId)).thenReturn(Optional.of(attempt));

        assertThatThrownBy(() -> recorder.record(eventId, correlationId, attemptId, studentId, courseId, reason, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Rejection student or course does not match the attempt");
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

        when(rejections.existsById(eventId)).thenReturn(false);
        when(outboxEvents.findById(correlationId)).thenReturn(Optional.of(closureEvent));
        when(attempts.findById(attemptId)).thenReturn(Optional.of(attempt));

        assertThatThrownBy(() -> recorder.record(eventId, correlationId, attemptId, studentId, courseId, reason, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Rejection student or course does not match the attempt");
    }

    @Test
    @DisplayName("Saves rejection entity when valid for CHALLENGE_COMPLETED closure and accepts 64-character reason")
    void savesRejectionForCompletedClosure() {
        String exact64Reason = "R".repeat(64);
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

        when(rejections.existsById(eventId)).thenReturn(false);
        when(outboxEvents.findById(correlationId)).thenReturn(Optional.of(closureEvent));
        when(attempts.findById(attemptId)).thenReturn(Optional.of(attempt));

        recorder.record(eventId, correlationId, attemptId, studentId, courseId, exact64Reason, invalidFields);

        ArgumentCaptor<AttemptLiquidationRejectionEntity> captor =
                ArgumentCaptor.forClass(AttemptLiquidationRejectionEntity.class);
        verify(rejections).insertIfAbsent(captor.capture());

        AttemptLiquidationRejectionEntity saved = captor.getValue();
        assertThat(saved.getEventId()).isEqualTo(eventId);
        assertThat(saved.getClosureEventId()).isEqualTo(correlationId);
        assertThat(saved.getAttemptId()).isEqualTo(attemptId);
        assertThat(saved.getReason()).isEqualTo(exact64Reason);
        assertThat(saved.getInvalidFields()).isEqualTo(invalidFields);
        assertThat(saved.getReceivedAt()).isNotNull();
    }

    @Test
    @DisplayName("Saves rejection entity when valid for CHALLENGE_ABORTED closure")
    void savesRejectionForAbortedClosure() {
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

        when(rejections.existsById(eventId)).thenReturn(false);
        when(outboxEvents.findById(correlationId)).thenReturn(Optional.of(closureEvent));
        when(attempts.findById(attemptId)).thenReturn(Optional.of(attempt));

        recorder.record(eventId, correlationId, attemptId, studentId, courseId, reason, null);

        ArgumentCaptor<AttemptLiquidationRejectionEntity> captor =
                ArgumentCaptor.forClass(AttemptLiquidationRejectionEntity.class);
        verify(rejections).insertIfAbsent(captor.capture());

        AttemptLiquidationRejectionEntity saved = captor.getValue();
        assertThat(saved.getEventId()).isEqualTo(eventId);
        assertThat(saved.getClosureEventId()).isEqualTo(correlationId);
        assertThat(saved.getAttemptId()).isEqualTo(attemptId);
        assertThat(saved.getReason()).isEqualTo(reason);
        assertThat(saved.getInvalidFields()).isNull();
    }

    @Test
    @DisplayName("Ignores duplicate quietly when the atomic insert reports an existing identity")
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

        when(rejections.existsById(eventId)).thenReturn(false).thenReturn(true);
        when(outboxEvents.findById(correlationId)).thenReturn(Optional.of(closureEvent));
        when(attempts.findById(attemptId)).thenReturn(Optional.of(attempt));
        when(rejections.insertIfAbsent(any())).thenReturn(0);

        recorder.record(eventId, correlationId, attemptId, studentId, courseId, reason, null);

        verify(rejections).insertIfAbsent(any());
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

        when(rejections.existsById(eventId)).thenReturn(false);
        when(outboxEvents.findById(correlationId)).thenReturn(Optional.of(closureEvent));
        when(attempts.findById(attemptId)).thenReturn(Optional.of(attempt));
        DataIntegrityViolationException otherError = new DataIntegrityViolationException("foreign key violation");
        when(rejections.insertIfAbsent(any())).thenThrow(otherError);

        assertThatThrownBy(() -> recorder.record(eventId, correlationId, attemptId, studentId, courseId, reason, null))
                .isSameAs(otherError);
    }
}
