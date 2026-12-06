package ar.edu.utn.frc.tup.p4.attempts.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptLifeDepletionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptLifeDepletionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;

/** Unit tests for {@link AccountingLifeDepletionRecorder}. */
@ExtendWith(MockitoExtension.class)
class AccountingLifeDepletionRecorderTest {

    @Mock
    private AttemptLifeDepletionRepository depletions;

    @Mock
    private AttemptRepository attempts;

    private AccountingLifeDepletionRecorder recorder;

    private final UUID eventId = UUID.randomUUID();
    private final UUID attemptId = UUID.randomUUID();
    private final UUID studentId = UUID.randomUUID();
    private final UUID courseId = UUID.randomUUID();
    private final Instant debitedAt = Instant.parse("2026-10-20T12:00:00Z");

    @BeforeEach
    void setUp() {
        recorder = new AccountingLifeDepletionRecorder(depletions, attempts);
    }

    @Test
    void ignoresDuplicateEventBeforeAttemptLookup() {
        when(depletions.existsById(eventId)).thenReturn(true);

        recorder.recordDepletion(eventId, attemptId, studentId, courseId, debitedAt);

        verify(attempts, never()).findById(any());
        verify(depletions, never()).saveAndFlush(any());
    }

    @Test
    void rejectsUnknownAttempt() {
        when(depletions.existsById(eventId)).thenReturn(false);
        when(attempts.findById(attemptId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> recorder.recordDepletion(eventId, attemptId, studentId, courseId, debitedAt))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Unknown attempt: " + attemptId);
    }

    @Test
    void rejectsStudentOrCourseMismatch() {
        when(depletions.existsById(eventId)).thenReturn(false);
        when(attempts.findById(attemptId)).thenReturn(Optional.of(AttemptEntity.builder()
                .id(attemptId)
                .organizationId(TestOrganizations.TEST_ORGANIZATION)
                .studentId(UUID.randomUUID())
                .courseId(courseId)
                .build()));

        assertThatThrownBy(() -> recorder.recordDepletion(eventId, attemptId, studentId, courseId, debitedAt))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Debit student or course does not match the attempt");

        when(attempts.findById(attemptId)).thenReturn(Optional.of(AttemptEntity.builder()
                .id(attemptId)
                .organizationId(TestOrganizations.TEST_ORGANIZATION)
                .studentId(studentId)
                .courseId(UUID.randomUUID())
                .build()));

        assertThatThrownBy(() -> recorder.recordDepletion(eventId, attemptId, studentId, courseId, debitedAt))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Debit student or course does not match the attempt");
    }

    @Test
    void recordsDepletionForMatchingAttempt() {
        when(depletions.existsById(eventId)).thenReturn(false);
        when(attempts.findById(attemptId)).thenReturn(Optional.of(matchingAttempt()));

        recorder.recordDepletion(eventId, attemptId, studentId, courseId, debitedAt);

        ArgumentCaptor<AttemptLifeDepletionEntity> captor = ArgumentCaptor.forClass(AttemptLifeDepletionEntity.class);
        verify(depletions).saveAndFlush(captor.capture());
        AttemptLifeDepletionEntity saved = captor.getValue();
        assertThat(saved.getEventId()).isEqualTo(eventId);
        assertThat(saved.getAttemptId()).isEqualTo(attemptId);
        assertThat(saved.getOrganizationId()).isEqualTo(TestOrganizations.TEST_ORGANIZATION);
        assertThat(saved.getStudentId()).isEqualTo(studentId);
        assertThat(saved.getCourseId()).isEqualTo(courseId);
        assertThat(saved.getDebitedAt()).isEqualTo(debitedAt);
        assertThat(saved.isReversed()).isFalse();
    }

    @Test
    void ignoresConcurrentDuplicateOnDataIntegrityViolationWhenRowExists() {
        when(depletions.existsById(eventId)).thenReturn(false, true);
        when(attempts.findById(attemptId)).thenReturn(Optional.of(matchingAttempt()));
        when(depletions.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("duplicate"));

        recorder.recordDepletion(eventId, attemptId, studentId, courseId, debitedAt);

        verify(depletions).saveAndFlush(any());
    }

    @Test
    void rethrowsDataIntegrityViolationWhenRowDoesNotExist() {
        when(depletions.existsById(eventId)).thenReturn(false, false);
        when(attempts.findById(attemptId)).thenReturn(Optional.of(matchingAttempt()));
        when(depletions.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("constraint"));

        assertThatThrownBy(() -> recorder.recordDepletion(eventId, attemptId, studentId, courseId, debitedAt))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void recordReversalMarksOnlyUnreversedDepletions() {
        AttemptLifeDepletionEntity unreversed = new AttemptLifeDepletionEntity(
                UUID.randomUUID(), attemptId, TestOrganizations.TEST_ORGANIZATION,
                studentId, courseId, debitedAt, debitedAt, false);
        AttemptLifeDepletionEntity alreadyReversed = new AttemptLifeDepletionEntity(
                UUID.randomUUID(), attemptId, TestOrganizations.TEST_ORGANIZATION,
                studentId, courseId, debitedAt, debitedAt, true);
        when(depletions.findByAttemptId(attemptId)).thenReturn(List.of(unreversed, alreadyReversed));

        recorder.recordReversal(attemptId);

        assertThat(unreversed.isReversed()).isTrue();
        assertThat(alreadyReversed.isReversed()).isTrue();
    }

    private AttemptEntity matchingAttempt() {
        return AttemptEntity.builder()
                .id(attemptId)
                .organizationId(TestOrganizations.TEST_ORGANIZATION)
                .studentId(studentId)
                .courseId(courseId)
                .build();
    }
}
