package ar.edu.utn.frc.tup.p4.attempts.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.integration.market.client.ReservationOutcome;
import ar.edu.utn.frc.tup.p4.shared.integration.market.dto.ReservedItem;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Unit tests for the durable asynchronous practical checkpoints. */
@SuppressWarnings({"PMD.CommentSize", "PMD.ExcessivePublicCount"})
class PracticalProvisioningTransactionsTest {

    private static final Instant FIXED_INSTANT = Instant.parse("2026-10-26T18:30:00Z");
    private static final Clock FIXED_CLOCK = Clock.fixed(FIXED_INSTANT, ZoneOffset.UTC);

    private AttemptRepository attempts;
    private PracticalProvisioningTransactions transactions;

    @BeforeEach
    void setUp() {
        attempts = mock(AttemptRepository.class);
        transactions = new PracticalProvisioningTransactions(attempts, FIXED_CLOCK);
    }

    @Test
    @DisplayName("find returns attempt when present")
    void findReturnsAttemptWhenPresent() {
        UUID attemptId = UUID.randomUUID();
        AttemptEntity entity = AttemptEntity.builder().id(attemptId).build();
        when(attempts.findById(attemptId)).thenReturn(Optional.of(entity));

        assertThat(transactions.find(attemptId)).isSameAs(entity);
    }

    @Test
    @DisplayName("find throws AttemptNotFoundException when missing")
    void findThrowsWhenMissing() {
        UUID attemptId = UUID.randomUUID();
        when(attempts.findById(attemptId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> transactions.find(attemptId))
                .isInstanceOf(AttemptNotFoundException.class);
    }

    @Test
    @DisplayName("saveWorkspaceDeadline only freezes a pending attempt without a deadline")
    void saveWorkspaceDeadlineFreezesOnce() {
        UUID attemptId = UUID.randomUUID();
        AttemptEntity entity = pending(attemptId);
        when(attempts.findByIdForUpdate(attemptId)).thenReturn(Optional.of(entity));
        when(attempts.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));

        Instant deadline = FIXED_INSTANT.plusSeconds(3600);
        AttemptEntity updated = transactions.saveWorkspaceDeadline(attemptId, deadline);

        assertThat(updated.getWorkspaceDeadline()).isEqualTo(deadline);
        verify(attempts).saveAndFlush(entity);
    }

    @Test
    @DisplayName("recordWorkspaceReady stamps the first READY observation")
    void recordWorkspaceReadyStampsOnce() {
        UUID attemptId = UUID.randomUUID();
        AttemptEntity entity = pending(attemptId);
        when(attempts.findByIdForUpdate(attemptId)).thenReturn(Optional.of(entity));
        when(attempts.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));

        AttemptEntity updated = transactions.recordWorkspaceReady(attemptId);

        assertThat(updated.getWorkspaceReadyAt()).isNotNull();
        verify(attempts).saveAndFlush(entity);
    }

    @Test
    @DisplayName("beginReservation records a new reservation without creating a generation")
    void beginReservationRecordsIntent() {
        UUID attemptId = UUID.randomUUID();
        AttemptEntity entity = pending(attemptId);
        when(attempts.findByIdForUpdate(attemptId)).thenReturn(Optional.of(entity));
        when(attempts.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));

        AttemptEntity updated = transactions.beginReservation(attemptId, true);
        assertThat(updated.getReservationRequestedAt()).isNotNull();
        assertThat(updated.getReservationGeneration()).isNull();
        verify(attempts).saveAndFlush(entity);
    }

    @Test
    @DisplayName("beginReservation skips a confirmed attempt")
    void beginReservationSkipsConfirmed() {
        UUID attemptId = UUID.randomUUID();
        AttemptEntity entity = pending(attemptId);
        entity.setReservationConfirmedAt(LocalDateTime.now(FIXED_CLOCK));
        when(attempts.findByIdForUpdate(attemptId)).thenReturn(Optional.of(entity));

        AttemptEntity updated = transactions.beginReservation(attemptId, true);
        assertThat(updated.getReservationConfirmedAt()).isNotNull();
        verify(attempts, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("beginReservation refuses to open a round while a release is owed")
    void beginReservationWaitsForRelease() {
        UUID attemptId = UUID.randomUUID();
        AttemptEntity entity = pending(attemptId);
        entity.setReservationGeneration(2);
        entity.setReleaseKey(UUID.randomUUID());
        entity.setReleaseRequestedAt(LocalDateTime.now(FIXED_CLOCK));
        when(attempts.findByIdForUpdate(attemptId)).thenReturn(Optional.of(entity));

        AttemptEntity updated = transactions.beginReservation(attemptId, true);
        assertThat(updated.getReleaseRequestedAt()).isNotNull();
        assertThat(updated.getReservationGeneration()).isEqualTo(2);
        verify(attempts, never()).saveAndFlush(any());
    }

    @Test
    void staleReleaseResponsesCannotModifyNewerRound() {
        UUID id = UUID.randomUUID();
        AttemptEntity entity = pending(id);
        UUID currentKey = UUID.randomUUID();
        entity.setReservationGeneration(2);
        entity.setReservationRequestedAt(LocalDateTime.now(FIXED_CLOCK));
        entity.setReservationConfirmedAt(LocalDateTime.now(FIXED_CLOCK));
        entity.setReleaseRequestedAt(LocalDateTime.now(FIXED_CLOCK));
        entity.setReleaseKey(currentKey);
        entity.setLifeHoldId("new-hold");
        when(attempts.findByIdForUpdate(id)).thenReturn(Optional.of(entity));

        transactions.confirmRelease(id, 1, UUID.randomUUID());
        transactions.confirmRelease(id, 2, UUID.randomUUID());
        transactions.requireReleaseReconciliation(id, 1, UUID.randomUUID());

        assertThat(entity.getReleaseConfirmedAt()).isNull();
        assertThat(entity.isReleaseReconciliationRequired()).isFalse();
        assertThat(entity.getLifeHoldId()).isEqualTo("new-hold");
        verify(attempts, never()).saveAndFlush(any());
    }

    @Test
    void staleReservationRejectionCannotAbortNewRound() {
        UUID id = UUID.randomUUID();
        AttemptEntity entity = pending(id);
        entity.setReservationGeneration(2);
        entity.setReservationRequestedAt(LocalDateTime.now(FIXED_CLOCK));
        when(attempts.findByIdForUpdate(id)).thenReturn(Optional.of(entity));

        assertThat(transactions.rejectReservation(id, 1, false, UUID.randomUUID())).isNull();
        assertThat(transactions.rejectReservation(id, 1, true, UUID.randomUUID())).isNull();
        assertThat(entity.getPracticalAbortRequestedAt()).isNull();
        assertThat(entity.getReservationRequestedAt()).isNotNull();
        verify(attempts, never()).saveAndFlush(any());
    }

    @Test
    void reservationRejectionPersistsFenceBeforeClosure() {
        UUID id = UUID.randomUUID();
        AttemptEntity entity = pending(id);
        entity.setReservationGeneration(1);
        entity.setReservationRequestedAt(LocalDateTime.now(FIXED_CLOCK));
        when(attempts.findByIdForUpdate(id)).thenReturn(Optional.of(entity));
        when(attempts.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));
        UUID key = UUID.randomUUID();

        transactions.rejectReservation(id, 1, false, key);
        transactions.confirmReservation(id, new ReservationOutcome("late", List.of()), ChallengeCategory.NORMAL, 1);

        assertThat(entity.getReleaseKey()).isEqualTo(key);
        assertThat(entity.getReleaseRequestedAt()).isNotNull();
        assertThat(entity.getPracticalAbortRequestedAt()).isNotNull();
        assertThat(entity.getReservationConfirmedAt()).isNull();
        assertThat(entity.getReservationRequestedAt()).isNotNull();
    }

    @Test
    void reconciliationRequirementDoesNotConfirmOrClearTheReservation() {
        UUID id = UUID.randomUUID();
        AttemptEntity entity = pending(id);
        entity.setReservationGeneration(1);
        entity.setReservationRequestedAt(LocalDateTime.now(FIXED_CLOCK));
        entity.setReleaseRequestedAt(LocalDateTime.now(FIXED_CLOCK));
        entity.setReleaseKey(UUID.randomUUID());
        when(attempts.findByIdForUpdate(id)).thenReturn(Optional.of(entity));
        when(attempts.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));

        transactions.requireReleaseReconciliation(id, 1, entity.getReleaseKey());
        transactions.confirmRelease(id, 1, entity.getReleaseKey());

        assertThat(entity.isReleaseReconciliationRequired()).isTrue();
        assertThat(entity.getReleaseConfirmedAt()).isNull();
        assertThat(entity.getReservationRequestedAt()).isNotNull();
    }

    @Test
    @DisplayName("a confirmed release clears the round and the next decision advances it once")
    void releaseAdvancesExactlyOneGeneration() {
        UUID attemptId = UUID.randomUUID();
        AttemptEntity entity = pending(attemptId);
        entity.setReservationGeneration(2);
        entity.setReservationRequestedAt(LocalDateTime.now(FIXED_CLOCK));
        entity.setReservationConfirmedAt(LocalDateTime.now(FIXED_CLOCK));
        entity.setLifeHoldId("hold-1");
        UUID releaseKey = UUID.randomUUID();
        when(attempts.findByIdForUpdate(attemptId)).thenReturn(Optional.of(entity));
        when(attempts.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));

        AttemptEntity begun = transactions.beginRelease(attemptId, releaseKey);
        assertThat(begun.getReleaseRequestedAt()).isNotNull();
        assertThat(begun.getReleaseKey()).isEqualTo(releaseKey);

        AttemptEntity released = transactions.confirmRelease(attemptId, 2, releaseKey);
        assertThat(released.getReleaseConfirmedAt()).isNotNull();
        assertThat(released.getReservationConfirmedAt()).isNull();
        assertThat(released.getReservationRequestedAt()).isNull();
        assertThat(released.getLifeHoldId()).isNull();

        AttemptEntity next = transactions.beginReservation(attemptId, true);
        assertThat(next.getReservationGeneration()).isEqualTo(3);
        assertThat(next.getReleaseConfirmedAt()).isNull();
        assertThat(next.getReleaseRequestedAt()).isNull();
        assertThat(next.getReleaseKey()).isNull();
    }

    @Test
    @DisplayName("confirmReservation persists the returned items and life hold")
    void confirmReservationPersistsOutcome() {
        UUID attemptId = UUID.randomUUID();
        UUID itemId = UUID.randomUUID();
        AttemptEntity entity = pending(attemptId);
        entity.setReservationRequestedAt(LocalDateTime.now(FIXED_CLOCK));
        when(attempts.findByIdForUpdate(attemptId)).thenReturn(Optional.of(entity));
        when(attempts.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));

        AttemptEntity updated = transactions.confirmReservation(attemptId,
                new ReservationOutcome("hold-1", List.of(
                        new ReservedItem(itemId, "BOOST_XP", new BigDecimal("1.5")))),
                ChallengeCategory.NORMAL, null);

        assertThat(updated.getLifeHoldId()).isEqualTo("hold-1");
        assertThat(updated.getUsedItems()).isEqualTo(itemId.toString());
        assertThat(updated.getReservationConfirmedAt()).isNotNull();
    }

    @Test
    void lateReservationCannotRecreateAnAlreadyReleasedRound() {
        UUID id = UUID.randomUUID();
        AttemptEntity entity = pending(id);
        entity.setReservationGeneration(1);
        entity.setReleaseRequestedAt(LocalDateTime.now(FIXED_CLOCK));
        entity.setReleaseConfirmedAt(LocalDateTime.now(FIXED_CLOCK));
        when(attempts.findByIdForUpdate(id)).thenReturn(Optional.of(entity));

        transactions.confirmReservation(id, new ReservationOutcome("late-hold", List.of()),
                ChallengeCategory.NORMAL, 1);

        assertThat(entity.getReservationConfirmedAt()).isNull();
        assertThat(entity.getLifeHoldId()).isNull();
        verify(attempts, never()).saveAndFlush(any());
    }

    @Test
    void activationAndReleaseIntentsExcludeEachOther() {
        UUID id = UUID.randomUUID();
        AttemptEntity entity = pending(id);
        entity.setReservationGeneration(1);
        entity.setReservationConfirmedAt(LocalDateTime.now(FIXED_CLOCK));
        entity.setReleaseRequestedAt(LocalDateTime.now(FIXED_CLOCK));
        when(attempts.findByIdForUpdate(id)).thenReturn(Optional.of(entity));

        transactions.saveActivationIntent(id, UUID.randomUUID(), LocalDateTime.now(FIXED_CLOCK), null);
        assertThat(entity.getActivationKey()).isNull();

        entity.setReleaseRequestedAt(null);
        entity.setActivationStartedAt(LocalDateTime.now(FIXED_CLOCK));
        transactions.beginRelease(id, UUID.randomUUID());
        assertThat(entity.getReleaseRequestedAt()).isNull();
        verify(attempts, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("saveActivationIntent rejects a second identity")
    void saveActivationIntentRejectsSecondKey() {
        UUID attemptId = UUID.randomUUID();
        AttemptEntity entity = pending(attemptId);
        entity.setActivationKey(UUID.randomUUID());
        when(attempts.findByIdForUpdate(attemptId)).thenReturn(Optional.of(entity));

        assertThatThrownBy(() -> transactions.saveActivationIntent(attemptId, UUID.randomUUID(),
                LocalDateTime.now(FIXED_CLOCK), null))
                .hasMessageContaining("activation identity");
    }

    @Test
    @DisplayName("clearActivationIntent discards only the matching pending intent")
    void clearActivationIntentDiscardsOnlyMatchingPendingIntent() {
        UUID attemptId = UUID.randomUUID();
        UUID key = UUID.randomUUID();
        AttemptEntity entity = pending(attemptId);
        entity.setActivationKey(key);
        entity.setActivationStartedAt(LocalDateTime.now(FIXED_CLOCK));
        entity.setActivationDeadline(LocalDateTime.now(FIXED_CLOCK).plusMinutes(30));
        when(attempts.findByIdForUpdate(attemptId)).thenReturn(Optional.of(entity));
        when(attempts.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));

        AttemptEntity cleared = transactions.clearActivationIntent(attemptId, key);

        assertThat(cleared.getActivationKey()).isNull();
        assertThat(cleared.getActivationStartedAt()).isNull();
        assertThat(cleared.getActivationDeadline()).isNull();
    }

    @Test
    @DisplayName("abort checkpoints record the durable delivery and its acknowledgement")
    void abortCheckpointsRecordDelivery() {
        UUID attemptId = UUID.randomUUID();
        AttemptEntity entity = pending(attemptId);
        when(attempts.findByIdForUpdate(attemptId)).thenReturn(Optional.of(entity));
        when(attempts.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));

        transactions.markAbortRequested(attemptId, "PREPARATION_TIMEOUT");
        transactions.confirmAbort(attemptId);

        assertThat(entity.getPracticalAbortRequestedAt()).isNotNull();
        assertThat(entity.getPracticalAbortConfirmedAt()).isNotNull();
        assertThat(entity.getPracticalAbortReason()).isEqualTo("PREPARATION_TIMEOUT");
    }

    private static AttemptEntity pending(UUID attemptId) {
        return AttemptEntity.builder()
                .id(attemptId)
                .status(AttemptStatus.PROVISIONING)
                .countsTowardBudget(Boolean.FALSE)
                .createdAt(LocalDateTime.now(FIXED_CLOCK))
                .build();
    }
}
