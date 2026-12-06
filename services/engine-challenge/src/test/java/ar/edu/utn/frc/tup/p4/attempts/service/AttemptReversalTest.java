package ar.edu.utn.frc.tup.p4.attempts.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptReversalRequest;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptReversalStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptAlreadyReversedException;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptNotSettledException;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.error.ReversalNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.events.ChallengeEventTypes;
import ar.edu.utn.frc.tup.p4.shared.events.ClosurePerformer;
import ar.edu.utn.frc.tup.p4.shared.error.CourseAccessDeniedException;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.CourseAccessClient;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptReversalEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptLiquidationConfirmationRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptReversalRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.outbox.AttemptClosureOutbox;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;

/** Verifies the guards and the recorded request of a settled-attempt reversal. */
@ExtendWith(MockitoExtension.class)
class AttemptReversalTest {

    private static final String REASON = "Duplicated evaluation after a regrade";

    @Mock
    private AttemptRepository attempts;

    @Mock
    private OutboxEventRepository outboxEvents;

    @Mock
    private AttemptReversalRepository reversals;

    @Mock
    private AttemptClosureOutbox closures;

    @Mock
    private AttemptLiquidationConfirmationRepository confirmations;
    @Mock
    private ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptGradeRevisionRepository revisions;

    @Mock private CourseAccessClient courseAccess;

    private AttemptReversal reversal;

    private final UUID attemptId = UUID.randomUUID();
    private final UUID challengeId = UUID.randomUUID();
    private final UUID studentId = UUID.randomUUID();
    private final UUID closureId = UUID.randomUUID();
    private final UUID reversalEventId = UUID.randomUUID();
    private final UUID professorId = UUID.randomUUID();
    private final UUID courseId = UUID.randomUUID();
    private final ClosurePerformer performer = ClosurePerformer.staff(professorId, false);

    @BeforeEach
    void setUp() {
        lenient().when(courseAccess.isEditorOf(any(), any(), any())).thenReturn(true);
        lenient().when(courseAccess.belongsToProfessor(any(), any(), any())).thenReturn(true);

        reversal = new AttemptReversal(attempts, outboxEvents, reversals, closures, confirmations, revisions, courseAccess);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void deniesUnassignedAndReadOnlyStaffReversal(boolean teachingAssignment) {
        when(attempts.findByIdAndOrganizationIdForUpdate(attemptId, TestOrganizations.TEST_ORGANIZATION))
                .thenReturn(Optional.of(attempt(challengeId)));
        lenient().when(courseAccess.belongsToProfessor(any(), any(), any())).thenReturn(teachingAssignment);
        when(courseAccess.isEditorOf(any(), any(), any())).thenReturn(false);

        assertThatThrownBy(() -> reversal.reverse(challengeId, attemptId, REASON, performer,
                TestOrganizations.TEST_ORGANIZATION)).isInstanceOf(CourseAccessDeniedException.class);

        verify(closures, never()).saveReversal(any(), any(), any(), any());
        verify(reversals, never()).save(any());
    }

    @Test
    void unassignedStaffCannotReadReversal() {
        when(attempts.findById(attemptId)).thenReturn(Optional.of(attempt(challengeId)));
        when(courseAccess.belongsToProfessor(any(), any(), any())).thenReturn(false);

        assertThatThrownBy(() -> reversal.getLatestReversal(challengeId, attemptId, performer,
                TestOrganizations.TEST_ORGANIZATION)).isInstanceOf(CourseAccessDeniedException.class);
        verify(reversals, never()).findFirstByAttemptIdOrderByRequestedAtDesc(any());
    }

    @Test
    void readOnlyStaffCanReadReversal() {
        when(attempts.findById(attemptId)).thenReturn(Optional.of(attempt(challengeId)));
        lenient().when(courseAccess.isEditorOf(any(), any(), any())).thenReturn(false);
        AttemptReversalEntity entity = new AttemptReversalEntity();
        when(reversals.findFirstByAttemptIdOrderByRequestedAtDesc(attemptId)).thenReturn(Optional.of(entity));

        assertThat(reversal.getLatestReversal(challengeId, attemptId, performer,
                TestOrganizations.TEST_ORGANIZATION)).isSameAs(entity);
        verify(courseAccess).belongsToProfessor(professorId, courseId, TestOrganizations.TEST_ORGANIZATION);
    }

    @Test
    void adminCanReadReversalWithoutAssignment() {
        when(attempts.findById(attemptId)).thenReturn(Optional.of(attempt(challengeId)));
        lenient().when(courseAccess.belongsToProfessor(any(), any(), any())).thenReturn(false);
        AttemptReversalEntity entity = new AttemptReversalEntity();
        when(reversals.findFirstByAttemptIdOrderByRequestedAtDesc(attemptId)).thenReturn(Optional.of(entity));

        assertThat(reversal.getLatestReversal(challengeId, attemptId, ClosurePerformer.staff(professorId, true),
                TestOrganizations.TEST_ORGANIZATION)).isSameAs(entity);
        verify(courseAccess, never()).belongsToProfessor(any(), any(), any());
    }

    @Test
    @DisplayName("Unknown attempt answers attempt-not-found")
    void unknownAttemptIsNotFound() {
        when(attempts.findByIdAndOrganizationIdForUpdate(attemptId, TestOrganizations.TEST_ORGANIZATION)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> reversal.reverse(challengeId, attemptId, REASON, performer, TestOrganizations.TEST_ORGANIZATION))
                .isInstanceOf(AttemptNotFoundException.class);
        verify(outboxEvents, never()).findFirstByAggregateIdAndEventTypeOrderByCreatedAtAsc(any(), any());
    }

    @Test
    @DisplayName("An attempt of another challenge answers attempt-not-found")
    void attemptOfAnotherChallengeIsNotFound() {
        when(attempts.findByIdAndOrganizationIdForUpdate(attemptId, TestOrganizations.TEST_ORGANIZATION)).thenReturn(Optional.of(attempt(UUID.randomUUID())));

        assertThatThrownBy(() -> reversal.reverse(challengeId, attemptId, REASON, performer, TestOrganizations.TEST_ORGANIZATION))
                .isInstanceOf(AttemptNotFoundException.class);
    }

    @Test
    @DisplayName("An open attempt answers attempt-not-settled instead of being reversed")
    void openAttemptIsNotSettled() {
        AttemptEntity open = attempt(challengeId);
        open.setStatus(AttemptStatus.STARTED);
        when(attempts.findByIdAndOrganizationIdForUpdate(attemptId, TestOrganizations.TEST_ORGANIZATION)).thenReturn(Optional.of(open));

        assertThatThrownBy(() -> reversal.reverse(challengeId, attemptId, REASON, performer, TestOrganizations.TEST_ORGANIZATION))
                .isInstanceOf(AttemptNotSettledException.class)
                .hasMessageContaining("its status is STARTED");
        verify(closures, never()).saveReversal(any(), any(), any(), any());
    }

    @Test
    @DisplayName("A settled attempt without a completed closure answers attempt-not-settled")
    void settledAttemptWithoutClosureIsNotSettled() {
        when(attempts.findByIdAndOrganizationIdForUpdate(attemptId, TestOrganizations.TEST_ORGANIZATION)).thenReturn(Optional.of(attempt(challengeId)));
        when(outboxEvents.findFirstByAggregateIdAndEventTypeOrderByCreatedAtAsc(
                attemptId, ChallengeEventTypes.CHALLENGE_COMPLETED)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> reversal.reverse(challengeId, attemptId, REASON, performer, TestOrganizations.TEST_ORGANIZATION))
                .isInstanceOf(AttemptNotSettledException.class)
                .hasMessageContaining("it has no completed closure");
    }

    @Test
    @DisplayName("A closure Accounting never applied answers attempt-not-settled (G09 #303)")
    void closureWithoutLiquidationConfirmationIsNotSettled() {
        when(attempts.findByIdAndOrganizationIdForUpdate(attemptId, TestOrganizations.TEST_ORGANIZATION)).thenReturn(Optional.of(attempt(challengeId)));
        when(outboxEvents.findFirstByAggregateIdAndEventTypeOrderByCreatedAtAsc(
                attemptId, ChallengeEventTypes.CHALLENGE_COMPLETED)).thenReturn(Optional.of(closure()));
        when(confirmations.existsByClosureEventId(closureId)).thenReturn(false);

        assertThatThrownBy(() -> reversal.reverse(challengeId, attemptId, REASON, performer, TestOrganizations.TEST_ORGANIZATION))
                .isInstanceOf(AttemptNotSettledException.class)
                .hasMessageContaining("Accounting has not applied its closure yet");
        verify(closures, never()).saveReversal(any(), any(), any(), any());
        verify(reversals, never()).save(any(AttemptReversalEntity.class));
    }

    @Test
    @DisplayName("An attempt with a pending reversal answers attempt-already-reversed")
    void attemptWithPendingReversalIsAlreadyReversed() {
        when(attempts.findByIdAndOrganizationIdForUpdate(attemptId, TestOrganizations.TEST_ORGANIZATION)).thenReturn(Optional.of(attempt(challengeId)));
        when(outboxEvents.findFirstByAggregateIdAndEventTypeOrderByCreatedAtAsc(
                attemptId, ChallengeEventTypes.CHALLENGE_COMPLETED)).thenReturn(Optional.of(closure()));
        when(confirmations.existsByClosureEventId(closureId)).thenReturn(true);
        when(reversals.existsByAttemptIdAndStatusIn(attemptId,
                List.of(AttemptReversalStatus.PENDING, AttemptReversalStatus.APPLIED)))
                .thenReturn(true);

        assertThatThrownBy(() -> reversal.reverse(challengeId, attemptId, REASON, performer, TestOrganizations.TEST_ORGANIZATION))
                .isInstanceOf(AttemptAlreadyReversedException.class);
        verify(closures, never()).saveReversal(any(), any(), any(), any());
    }

    @Test
    @DisplayName("A duplicate reversal request with a different reason is also rejected with already-reversed")
    void duplicateReversalWithDifferentReasonIsAlreadyReversed() {
        when(attempts.findByIdAndOrganizationIdForUpdate(attemptId, TestOrganizations.TEST_ORGANIZATION)).thenReturn(Optional.of(attempt(challengeId)));
        when(outboxEvents.findFirstByAggregateIdAndEventTypeOrderByCreatedAtAsc(
                attemptId, ChallengeEventTypes.CHALLENGE_COMPLETED)).thenReturn(Optional.of(closure()));
        when(confirmations.existsByClosureEventId(closureId)).thenReturn(true);
        when(reversals.existsByAttemptIdAndStatusIn(attemptId,
                List.of(AttemptReversalStatus.PENDING, AttemptReversalStatus.APPLIED)))
                .thenReturn(true);

        assertThatThrownBy(() -> reversal.reverse(challengeId, attemptId, "Completely different reason", performer, TestOrganizations.TEST_ORGANIZATION))
                .isInstanceOf(AttemptAlreadyReversedException.class);
        verify(closures, never()).saveReversal(any(), any(), any(), any());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    @DisplayName("An editor or admin records a pending reversal tied to the published event")
    void settledAttemptRecordsPendingReversal(boolean admin) {
        ClosurePerformer authorized = ClosurePerformer.staff(professorId, admin);
        lenient().when(courseAccess.isEditorOf(any(), any(), any())).thenReturn(!admin);
        when(attempts.findByIdAndOrganizationIdForUpdate(attemptId, TestOrganizations.TEST_ORGANIZATION)).thenReturn(Optional.of(attempt(challengeId)));
        OutboxEventEntity closure = closure();
        when(outboxEvents.findFirstByAggregateIdAndEventTypeOrderByCreatedAtAsc(
                attemptId, ChallengeEventTypes.CHALLENGE_COMPLETED)).thenReturn(Optional.of(closure));
        when(confirmations.existsByClosureEventId(closureId)).thenReturn(true);
        when(reversals.existsByAttemptIdAndStatusIn(any(), any())).thenReturn(false);
        when(closures.saveReversal(any(), any(), any(), any())).thenReturn(reversalEventId);
        when(reversals.save(any(AttemptReversalEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        AttemptReversalEntity recorded = reversal.reverse(challengeId, attemptId, REASON, authorized, TestOrganizations.TEST_ORGANIZATION);

        ArgumentCaptor<AttemptReversalEntity> captor = ArgumentCaptor.forClass(AttemptReversalEntity.class);
        verify(reversals).save(captor.capture());
        assertThat(recorded.getEventId()).isEqualTo(reversalEventId);
        assertThat(captor.getValue().getClosureEventId()).isEqualTo(closureId);
        assertThat(captor.getValue().getAttemptId()).isEqualTo(attemptId);
        assertThat(captor.getValue().getReason()).isEqualTo(REASON);
        assertThat(captor.getValue().getRequestedBy()).isEqualTo(professorId);
        assertThat(captor.getValue().getRequestedByRole()).isEqualTo(authorized.role());
        assertThat(captor.getValue().getStatus()).isEqualTo(AttemptReversalStatus.PENDING);
        assertThat(captor.getValue().getRequestedAt()).isNotNull();
        verify(closures).saveReversal(any(), any(), any(), any());
    }

    @Test
    @DisplayName("A concurrent second reversal answers attempt-already-reversed")
    void concurrentReversalIsAlreadyReversed() {
        when(attempts.findByIdAndOrganizationIdForUpdate(attemptId, TestOrganizations.TEST_ORGANIZATION)).thenReturn(Optional.of(attempt(challengeId)));
        when(outboxEvents.findFirstByAggregateIdAndEventTypeOrderByCreatedAtAsc(
                attemptId, ChallengeEventTypes.CHALLENGE_COMPLETED)).thenReturn(Optional.of(closure()));
        when(confirmations.existsByClosureEventId(closureId)).thenReturn(true);
        when(reversals.existsByAttemptIdAndStatusIn(any(), any())).thenReturn(false);
        when(closures.saveReversal(any(), any(), any(), any())).thenReturn(reversalEventId);
        when(reversals.save(any(AttemptReversalEntity.class)))
                .thenThrow(new DataIntegrityViolationException("uq_attempt_reversal_open"));

        assertThatThrownBy(() -> reversal.reverse(challengeId, attemptId, REASON, performer, TestOrganizations.TEST_ORGANIZATION))
                .isInstanceOf(AttemptAlreadyReversedException.class);
    }

    @Test
    @DisplayName("A blank reason is rejected before touching the database")
    void blankReasonIsRejected() {
        assertThatThrownBy(() -> reversal.reverse(challengeId, attemptId, "   ", performer, TestOrganizations.TEST_ORGANIZATION))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Reversal reason cannot be blank");
        verify(attempts, never()).findByIdAndOrganizationIdForUpdate(any(), any());
    }

    @Test
    @DisplayName("A reason longer than Accounting's ledger limit is rejected before touching the database")
    void oversizedReasonIsRejected() {
        assertThatThrownBy(() -> reversal.reverse(challengeId, attemptId,
                "x".repeat(AttemptReversalRequest.REASON_MAX_LENGTH + 1), performer, TestOrganizations.TEST_ORGANIZATION))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Reversal reason exceeds 100 characters");
        verify(attempts, never()).findByIdAndOrganizationIdForUpdate(any(), any());
    }

    @Test
    @DisplayName("getLatestReversal throws AttemptNotFoundException when attempt does not exist")
    void getLatestReversalUnknownAttemptThrowsNotFound() {
        when(attempts.findById(attemptId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> reversal.getLatestReversal(challengeId, attemptId, performer, TestOrganizations.TEST_ORGANIZATION))
                .isInstanceOf(AttemptNotFoundException.class);
        verify(reversals, never()).findFirstByAttemptIdOrderByRequestedAtDesc(any());
    }

    @Test
    @DisplayName("getLatestReversal throws AttemptNotFoundException when attempt belongs to another challenge")
    void getLatestReversalAnotherChallengeThrowsNotFound() {
        when(attempts.findById(attemptId)).thenReturn(Optional.of(attempt(UUID.randomUUID())));

        assertThatThrownBy(() -> reversal.getLatestReversal(challengeId, attemptId, performer, TestOrganizations.TEST_ORGANIZATION))
                .isInstanceOf(AttemptNotFoundException.class);
        verify(reversals, never()).findFirstByAttemptIdOrderByRequestedAtDesc(any());
    }

    @Test
    @DisplayName("A reversal from another organization is not visible")
    void getLatestReversalAnotherOrganizationThrowsNotFound() {
        when(attempts.findById(attemptId)).thenReturn(Optional.of(attempt(challengeId)));

        assertThatThrownBy(() -> reversal.getLatestReversal(challengeId, attemptId, performer, UUID.randomUUID()))
                .isInstanceOf(AttemptNotFoundException.class);
        verify(reversals, never()).findFirstByAttemptIdOrderByRequestedAtDesc(any());
    }

    @Test
    @DisplayName("getLatestReversal throws ReversalNotFoundException when attempt has no reversal")
    void getLatestReversalNoReversalThrowsReversalNotFound() {
        when(attempts.findById(attemptId)).thenReturn(Optional.of(attempt(challengeId)));
        when(reversals.findFirstByAttemptIdOrderByRequestedAtDesc(attemptId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> reversal.getLatestReversal(challengeId, attemptId, performer, TestOrganizations.TEST_ORGANIZATION))
                .isInstanceOf(ReversalNotFoundException.class)
                .hasMessageContaining("No reversal found for attempt " + attemptId);
    }

    @Test
    @DisplayName("getLatestReversal returns latest reversal when present")
    void getLatestReversalSuccessReturnsEntity() {
        AttemptReversalEntity entity = new AttemptReversalEntity();
        entity.setEventId(reversalEventId);
        entity.setAttemptId(attemptId);
        entity.setStatus(AttemptReversalStatus.PENDING);
        entity.setReason(REASON);

        when(attempts.findById(attemptId)).thenReturn(Optional.of(attempt(challengeId)));
        when(reversals.findFirstByAttemptIdOrderByRequestedAtDesc(attemptId)).thenReturn(Optional.of(entity));

        AttemptReversalEntity result = reversal.getLatestReversal(challengeId, attemptId, performer, TestOrganizations.TEST_ORGANIZATION);
        assertThat(result).isNotNull();
        assertThat(result.getEventId()).isEqualTo(reversalEventId);
        assertThat(result.getStatus()).isEqualTo(AttemptReversalStatus.PENDING);
    }

    private AttemptEntity attempt(UUID ofChallenge) {
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .challengeId(ofChallenge)
                .courseId(courseId)
                .studentId(studentId)
                .status(AttemptStatus.COMPLETED)
                .category(ChallengeCategory.NORMAL)
                .build();
        return attempt;
    }

    private OutboxEventEntity closure() {
        return OutboxEventEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(closureId)
                .eventType(ChallengeEventTypes.CHALLENGE_COMPLETED)
                .aggregateId(attemptId)
                .build();
    }
}
