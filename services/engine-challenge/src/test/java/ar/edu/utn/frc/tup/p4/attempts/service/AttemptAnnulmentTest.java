package ar.edu.utn.frc.tup.p4.attempts.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptAlreadyClosedException;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.events.ClosurePerformer;
import ar.edu.utn.frc.tup.p4.shared.error.CourseAccessDeniedException;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.CourseAccessClient;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

/** Unit tests for administrative attempt annulment validation and exceptional closure. */
@ExtendWith(MockitoExtension.class)
@SuppressWarnings("PMD.CommentSize")
class AttemptAnnulmentTest {

    @Mock private AttemptRepository attemptRepository;
    @Mock private AttemptExceptionalClosure exceptionalClosure;

    @Mock private CourseAccessClient courseAccess;

    private AttemptAnnulment annulment;

    private final UUID challengeId = UUID.randomUUID();
    private final UUID attemptId = UUID.randomUUID();
    private final UUID staffId = UUID.randomUUID();
    private final ClosurePerformer performer = ClosurePerformer.staff(staffId, false);

    @BeforeEach
    void setUp() {
        lenient().when(courseAccess.isEditorOf(any(), any(), any())).thenReturn(true);

        annulment = new AttemptAnnulment(attemptRepository, exceptionalClosure, courseAccess);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void deniesUnassignedAndReadOnlyStaff(boolean teachingAssignment) {
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId).challengeId(challengeId).courseId(UUID.randomUUID())
                .status(AttemptStatus.STARTED).build();
        when(attemptRepository.findByIdAndOrganizationIdForUpdate(attemptId, TestOrganizations.TEST_ORGANIZATION))
                .thenReturn(Optional.of(attempt));
        lenient().when(courseAccess.belongsToProfessor(any(), any(), any())).thenReturn(teachingAssignment);
        when(courseAccess.isEditorOf(any(), any(), any())).thenReturn(false);

        assertThatThrownBy(() -> annulment.annul(challengeId, attemptId, "Denied", performer,
                TestOrganizations.TEST_ORGANIZATION)).isInstanceOf(CourseAccessDeniedException.class);

        assertThat(attempt.getCountsTowardBudget()).isNull();
        verify(exceptionalClosure, never()).closeAsCancelled(any(), any(), any());
    }

    @Test
    void adminAnnulsWithoutAssignment() {
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId).challengeId(challengeId).status(AttemptStatus.STARTED).build();
        when(attemptRepository.findByIdAndOrganizationIdForUpdate(attemptId, TestOrganizations.TEST_ORGANIZATION))
                .thenReturn(Optional.of(attempt));
        lenient().when(courseAccess.isEditorOf(any(), any(), any())).thenReturn(false);
        ClosurePerformer admin = ClosurePerformer.staff(staffId, true);

        assertThat(annulment.annul(challengeId, attemptId, "Admin", admin,
                TestOrganizations.TEST_ORGANIZATION)).isSameAs(attempt);

        verify(exceptionalClosure).closeAsCancelled(attemptId, "Admin", admin);
        verify(courseAccess, never()).isEditorOf(any(), any(), any());
    }

    @Test
    void anotherOrganizationRemainsNotFoundEvenForAdmin() {
        AttemptEntity attempt = AttemptEntity.builder().organizationId(UUID.randomUUID())
                .id(attemptId).challengeId(challengeId).status(AttemptStatus.STARTED).build();
        when(attemptRepository.findByIdAndOrganizationIdForUpdate(attemptId, TestOrganizations.TEST_ORGANIZATION))
                .thenReturn(Optional.of(attempt));

        assertThatThrownBy(() -> annulment.annul(challengeId, attemptId, "Admin",
                ClosurePerformer.staff(staffId, true), TestOrganizations.TEST_ORGANIZATION))
                .isInstanceOf(AttemptNotFoundException.class);
        verify(exceptionalClosure, never()).closeAsCancelled(any(), any(), any());
    }

    @Test
    @DisplayName("Throws AttemptNotFoundException when the locked attempt does not exist")
    void throwsNotFoundWhenAttemptDoesNotExist() {
        when(attemptRepository.findByIdAndOrganizationIdForUpdate(attemptId, TestOrganizations.TEST_ORGANIZATION)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> annulment.annul(challengeId, attemptId, "Cancelled by staff", performer, TestOrganizations.TEST_ORGANIZATION))
                .isInstanceOf(AttemptNotFoundException.class);

        verify(exceptionalClosure, never()).closeAsCancelled(any(), any(), any());
    }

    @Test
    @DisplayName("Throws AttemptNotFoundException when the attempt belongs to a different challenge")
    void throwsNotFoundWhenAttemptBelongsToDifferentChallenge() {
        UUID differentChallengeId = UUID.randomUUID();
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .challengeId(differentChallengeId)
                .status(AttemptStatus.STARTED)
                .build();

        when(attemptRepository.findByIdAndOrganizationIdForUpdate(attemptId, TestOrganizations.TEST_ORGANIZATION)).thenReturn(Optional.of(attempt));

        assertThatThrownBy(() -> annulment.annul(challengeId, attemptId, "Invalid challenge context", performer, TestOrganizations.TEST_ORGANIZATION))
                .isInstanceOf(AttemptNotFoundException.class);

        verify(exceptionalClosure, never()).closeAsCancelled(any(), any(), any());
    }

    @ParameterizedTest
    @EnumSource(value = AttemptStatus.class, names = {"COMPLETED", "FAILED"})
    @DisplayName("Throws AttemptAlreadyClosedException when attempting to annul a closed attempt")
    void throwsAlreadyClosedWhenAttemptIsClosed(AttemptStatus closedStatus) {
        AttemptEntity closedAttempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .challengeId(challengeId)
                .status(closedStatus)
                .build();

        when(attemptRepository.findByIdAndOrganizationIdForUpdate(attemptId, TestOrganizations.TEST_ORGANIZATION)).thenReturn(Optional.of(closedAttempt));

        assertThatThrownBy(() -> annulment.annul(challengeId, attemptId, "Already closed", performer, TestOrganizations.TEST_ORGANIZATION))
                .isInstanceOf(AttemptAlreadyClosedException.class)
                .satisfies(error -> {
                    AttemptAlreadyClosedException typed = (AttemptAlreadyClosedException) error;
                    assertThat(typed.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(typed.getMessage()).contains(closedStatus.name());
                });

        verify(exceptionalClosure, never()).closeAsCancelled(any(), any(), any());
    }

    @Test
    @DisplayName("Closes open attempt as cancelled and delegates to exceptional closure")
    void annulsOpenStartedAttempt() {
        AttemptEntity openAttempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .challengeId(challengeId)
                .status(AttemptStatus.STARTED)
                .build();

        when(attemptRepository.findByIdAndOrganizationIdForUpdate(attemptId, TestOrganizations.TEST_ORGANIZATION)).thenReturn(Optional.of(openAttempt));

        AttemptEntity result = annulment.annul(challengeId, attemptId, "Interrupted session", performer, TestOrganizations.TEST_ORGANIZATION);

        assertThat(result).isSameAs(openAttempt);
        verify(exceptionalClosure).closeAsCancelled(attemptId, "Interrupted session", performer);
    }

    @Test
    @DisplayName("Closes submitted or non-terminal attempt as cancelled when not yet completed")
    void annulsPendingAttempt() {
        AttemptEntity pendingAttempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .challengeId(challengeId)
                .status(AttemptStatus.SUBMITTED)
                .build();

        when(attemptRepository.findByIdAndOrganizationIdForUpdate(attemptId, TestOrganizations.TEST_ORGANIZATION)).thenReturn(Optional.of(pendingAttempt));

        AttemptEntity result = annulment.annul(challengeId, attemptId, "Academic waiver", performer, TestOrganizations.TEST_ORGANIZATION);

        assertThat(result).isSameAs(pendingAttempt);
        verify(exceptionalClosure).closeAsCancelled(attemptId, "Academic waiver", performer);
    }

    @ParameterizedTest
    @EnumSource(value = AttemptStatus.class, names = {"PROVISIONING", "STARTED"})
    @DisplayName("An annulled attempt that was never submitted does not consume the retry budget")
    void neverSubmittedAttemptDoesNotCountTowardBudget(AttemptStatus status) {
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId).challengeId(challengeId).status(status).build();
        when(attemptRepository.findByIdAndOrganizationIdForUpdate(attemptId, TestOrganizations.TEST_ORGANIZATION)).thenReturn(Optional.of(attempt));

        annulment.annul(challengeId, attemptId, "Infrastructure failure", performer, TestOrganizations.TEST_ORGANIZATION);

        assertThat(attempt.getCountsTowardBudget()).isFalse();
        verify(exceptionalClosure).closeAsCancelled(attemptId, "Infrastructure failure", performer);
    }

    @ParameterizedTest
    @EnumSource(value = AttemptStatus.class, names = {"SUBMITTED", "EVALUATING", "PENDING_MANUAL"})
    @DisplayName("An annulled attempt that was already submitted keeps counting toward the retry budget")
    void submittedAttemptKeepsCountingTowardBudget(AttemptStatus status) {
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId).challengeId(challengeId).status(status).build();
        when(attemptRepository.findByIdAndOrganizationIdForUpdate(attemptId, TestOrganizations.TEST_ORGANIZATION)).thenReturn(Optional.of(attempt));

        annulment.annul(challengeId, attemptId, "Duplicate", performer, TestOrganizations.TEST_ORGANIZATION);

        assertThat(attempt.getCountsTowardBudget()).isNull();
        verify(exceptionalClosure).closeAsCancelled(attemptId, "Duplicate", performer);
    }
}
