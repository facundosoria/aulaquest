package ar.edu.utn.frc.tup.p4.attempts.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptReversalStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.events.ChallengeEventTypes;
import ar.edu.utn.frc.tup.p4.shared.integration.market.client.ChallengeLifeOutcomeClient;
import ar.edu.utn.frc.tup.p4.shared.integration.market.dto.AccountingLifeOutcomeResponse;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptGradeRevisionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptLifeOutcomeReconciliationEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptLiquidationConfirmationEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptResultPropagationEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptReversalEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptGradeRevisionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptLifeOutcomeReconciliationRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptLiquidationConfirmationRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptResultPropagationRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptReversalRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.OutboxEventRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mock.env.MockEnvironment;

/** Reversal, pending-operation and gating rules of life-outcome reconciliation (fake transport). */
@ExtendWith(MockitoExtension.class)
@SuppressWarnings({"PMD.CommentSize", "PMD.CouplingBetweenObjects", "PMD.ExcessiveImports",
        "PMD.TooManyFields", "PMD.TooManyMethods"})
class AttemptLifeOutcomeReconcilerTest {
    private static final Instant NOW = Instant.parse("2026-10-10T15:00:00Z");
    private static final UUID ATTEMPT_ID = UUID.randomUUID();
    private static final UUID STUDENT_ID = UUID.randomUUID();
    private static final UUID COURSE_ID = UUID.randomUUID();
    private static final UUID CLOSURE_ID = UUID.randomUUID();
    private static final UUID INITIAL_EVENT = UUID.randomUUID();
    private static final UUID REVERSAL_EVENT = UUID.randomUUID();

    @Mock private AttemptRepository attempts;
    @Mock private OutboxEventRepository outboxEvents;
    @Mock private AttemptLiquidationConfirmationRepository confirmations;
    @Mock private AttemptGradeRevisionRepository revisions;
    @Mock private AttemptResultPropagationRepository propagations;
    @Mock private AttemptReversalRepository reversals;
    @Mock private AttemptLifeOutcomeReconciliationRepository reconciliations;
    @Mock private ObjectProvider<ChallengeLifeOutcomeClient> provider;
    @Mock private ChallengeLifeOutcomeClient accounting;

    private AttemptLifeOutcomeReconciler reconciler;
    private AttemptEntity attempt;

    @BeforeEach
    void setUp() {
        reconciler = newReconciler(true);
        attempt = AttemptEntity.builder()
                .organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(ATTEMPT_ID)
                .studentId(STUDENT_ID)
                .courseId(COURSE_ID)
                .status(AttemptStatus.COMPLETED)
                .build();
        lenient().when(provider.getIfAvailable()).thenReturn(accounting);
        lenient().when(attempts.findById(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        lenient().when(outboxEvents.findByAggregateId(ATTEMPT_ID)).thenReturn(List.of(
                OutboxEventEntity.builder().id(CLOSURE_ID).eventType(ChallengeEventTypes.CHALLENGE_COMPLETED).build()));
        lenient().when(outboxEvents.findByIdForUpdate(CLOSURE_ID)).thenReturn(Optional.of(
                OutboxEventEntity.builder().id(CLOSURE_ID).build()));
        lenient().when(confirmations.findByClosureEventIdOrderByReceivedAtDesc(CLOSURE_ID)).thenReturn(List.of(
                new AttemptLiquidationConfirmationEntity(INITIAL_EVENT, CLOSURE_ID, ATTEMPT_ID, NOW)));
        lenient().when(revisions.findByAttemptIdOrderBySourceRevisionAsc(ATTEMPT_ID)).thenReturn(List.of());
        lenient().when(propagations.findByAttemptIdOrderByResultRevisionAsc(ATTEMPT_ID)).thenReturn(List.of());
        lenient().when(reversals.findByAttemptIdIn(List.of(ATTEMPT_ID))).thenReturn(List.of());
        lenient().when(reconciliations.findByAttemptIdOrderByOutcomeVersionDesc(ATTEMPT_ID)).thenReturn(List.of());
    }

    private AttemptLifeOutcomeReconciler newReconciler(boolean enabled) {
        return new AttemptLifeOutcomeReconciler(attempts, outboxEvents, confirmations, revisions, propagations,
                reversals, reconciliations, provider, Clock.fixed(NOW, ZoneOffset.UTC),
                new MockEnvironment().withProperty("app.accounting.life-outcome-reconciliation.enabled",
                        String.valueOf(enabled)));
    }

    private AccountingLifeOutcomeResponse snapshot(String status, int revision, int version, UUID correlation,
            boolean reversed, Integer net) {
        return new AccountingLifeOutcomeResponse(COURSE_ID, STUDENT_ID, ATTEMPT_ID, status, "COMPLETED",
                reversed, version, revision, correlation, INITIAL_EVENT, -1, "LIFE_CONSUMED", net, net,
                "LIFE_CONSUMED");
    }

    private AttemptReversalEntity reversal(AttemptReversalStatus status) {
        AttemptReversalEntity row = new AttemptReversalEntity();
        row.setClosureEventId(CLOSURE_ID);
        row.setAttemptId(ATTEMPT_ID);
        row.setStatus(status);
        row.setResultRevision(1);
        row.setResponseEventId(REVERSAL_EVENT);
        return row;
    }

    private void accountingReturns(AccountingLifeOutcomeResponse snapshot) {
        when(accounting.fetchLifeOutcome(TestOrganizations.TEST_ORGANIZATION, COURSE_ID, STUDENT_ID, ATTEMPT_ID))
                .thenReturn(Optional.of(snapshot));
    }

    @Test
    void disabledFlagOrMissingClientNeverCallsAccounting() {
        assertThat(newReconciler(false).reconcile(ATTEMPT_ID)).isFalse();
        when(provider.getIfAvailable()).thenReturn(null);
        assertThat(reconciler.reconcile(ATTEMPT_ID)).isFalse();
        verifyNoInteractions(accounting);
        verify(reconciliations, never()).save(any());
    }

    @Test
    void aPendingReversalOrPendingGradeRevisionBlocksReconciliationBeforeAnyRead() {
        lenient().when(reversals.findByAttemptIdIn(List.of(ATTEMPT_ID)))
                .thenReturn(List.of(reversal(AttemptReversalStatus.PENDING)));
        assertThat(reconciler.reconcile(ATTEMPT_ID)).isFalse();

        lenient().when(reversals.findByAttemptIdIn(List.of(ATTEMPT_ID))).thenReturn(List.of());
        AttemptGradeRevisionEntity pending = AttemptGradeRevisionEntity.builder()
                .applicationStatus(AttemptGradeRectification.PENDING).build();
        when(revisions.findByAttemptIdOrderBySourceRevisionAsc(ATTEMPT_ID)).thenReturn(List.of(pending));
        assertThat(reconciler.reconcile(ATTEMPT_ID)).isFalse();
        verifyNoInteractions(accounting);
    }

    @Test
    void accountingAheadWithAReversalMotorHasNotAppliedStaysPending() {
        accountingReturns(snapshot("REVERSED", 0, 2, REVERSAL_EVENT, true, 0));

        assertThat(reconciler.reconcile(ATTEMPT_ID)).isFalse();
        verify(reconciliations, never()).save(any());
    }

    @Test
    void anAppliedReversalIsReconciledWithItsOwnEventAndTheLastConfirmedRevision() {
        when(reversals.findByAttemptIdIn(List.of(ATTEMPT_ID))).thenReturn(List.of(reversal(AttemptReversalStatus.APPLIED)));
        accountingReturns(snapshot("REVERSED", 0, 2, REVERSAL_EVENT, true, 0));

        assertThat(reconciler.reconcile(ATTEMPT_ID)).isTrue();

        ArgumentCaptor<AttemptLifeOutcomeReconciliationEntity> saved =
                ArgumentCaptor.forClass(AttemptLifeOutcomeReconciliationEntity.class);
        verify(reconciliations).save(saved.capture());
        assertThat(saved.getValue().getReversed()).isTrue();
        assertThat(saved.getValue().getResultRevision()).isEqualTo(1);
        assertThat(saved.getValue().getOutcomeVersion()).isEqualTo(2);
        assertThat(saved.getValue().getCorrelationId()).isEqualTo(REVERSAL_EVENT);
        assertThat(saved.getValue().getReconciledAt()).isEqualTo(NOW);
    }

    @Test
    void anAppliedReversalRejectsTheInitialSnapshotAndAWrongCorrelation() {
        when(reversals.findByAttemptIdIn(List.of(ATTEMPT_ID))).thenReturn(List.of(reversal(AttemptReversalStatus.APPLIED)));

        accountingReturns(snapshot("SETTLED", 0, 1, INITIAL_EVENT, false, -1));
        assertThat(reconciler.reconcile(ATTEMPT_ID)).isFalse();
        accountingReturns(snapshot("REVERSED", 0, 2, UUID.randomUUID(), true, 0));
        assertThat(reconciler.reconcile(ATTEMPT_ID)).isFalse();
        accountingReturns(snapshot("REVERSED", 0, 1, REVERSAL_EVENT, true, 0));
        assertThat(reconciler.reconcile(ATTEMPT_ID)).isFalse();
        verify(reconciliations, never()).save(any());
    }

    @Test
    void anAppliedReversalWithoutItsAccountingEventCannotBeVerified() {
        AttemptReversalEntity row = reversal(AttemptReversalStatus.APPLIED);
        row.setResponseEventId(null);
        when(reversals.findByAttemptIdIn(List.of(ATTEMPT_ID))).thenReturn(List.of(row));

        assertThat(reconciler.reconcile(ATTEMPT_ID)).isFalse();
        verifyNoInteractions(accounting);
    }

    @Test
    void anAttemptThatIsNotClosedOrHasNoUniqueConfirmationIsNotReconciled() {
        attempt.setStatus(AttemptStatus.STARTED);
        assertThat(reconciler.reconcile(ATTEMPT_ID)).isFalse();

        attempt.setStatus(AttemptStatus.COMPLETED);
        when(confirmations.findByClosureEventIdOrderByReceivedAtDesc(CLOSURE_ID)).thenReturn(List.of());
        assertThat(reconciler.reconcile(ATTEMPT_ID)).isFalse();
        verifyNoInteractions(accounting);
    }

    @Test
    void handlesMissingClosureEmptyRemoteSnapshotLockLossAndThrottling() {
        when(outboxEvents.findByAggregateId(ATTEMPT_ID)).thenReturn(List.of());
        assertThat(reconciler.reconcile(ATTEMPT_ID)).isFalse();

        when(outboxEvents.findByAggregateId(ATTEMPT_ID)).thenReturn(List.of(
                OutboxEventEntity.builder().id(CLOSURE_ID).eventType(ChallengeEventTypes.CHALLENGE_COMPLETED).build()));
        when(accounting.fetchLifeOutcome(TestOrganizations.TEST_ORGANIZATION, COURSE_ID, STUDENT_ID, ATTEMPT_ID))
                .thenReturn(Optional.empty());
        assertThat(reconciler.reconcile(ATTEMPT_ID)).isFalse();

        accountingReturns(snapshot("SETTLED", 0, 1, INITIAL_EVENT, false, -1));
        when(outboxEvents.findByIdForUpdate(CLOSURE_ID)).thenReturn(Optional.empty());
        assertThat(reconciler.reconcile(ATTEMPT_ID)).isFalse();

        when(outboxEvents.findByIdForUpdate(CLOSURE_ID)).thenReturn(Optional.of(
                OutboxEventEntity.builder().id(CLOSURE_ID).build()));
        when(revisions.findByAttemptIdOrderBySourceRevisionAsc(ATTEMPT_ID))
                .thenReturn(List.of())
                .thenReturn(List.of(AttemptGradeRevisionEntity.builder()
                        .applicationStatus(AttemptGradeRectification.PENDING).build()));
        assertThat(reconciler.reconcile(ATTEMPT_ID)).isFalse();

        when(revisions.findByAttemptIdOrderBySourceRevisionAsc(ATTEMPT_ID)).thenReturn(List.of());
        AttemptLifeOutcomeReconciler throttled = new AttemptLifeOutcomeReconciler(
                attempts, outboxEvents, confirmations, revisions, propagations, reversals, reconciliations,
                provider, Clock.fixed(NOW, ZoneOffset.UTC),
                new MockEnvironment()
                        .withProperty("app.accounting.life-outcome-reconciliation.enabled", "true")
                        .withProperty("app.accounting.life-outcome-reconciliation.min-interval-seconds", "60"));
        assertThat(throttled.reconcile(ATTEMPT_ID)).isTrue();
        assertThat(throttled.reconcile(ATTEMPT_ID)).isFalse();
    }

    @Test
    void verifiesIdentityReversalFlagNetDeltaRevisionCorrelationAndInitialVersion() {
        accountingReturns(new AccountingLifeOutcomeResponse(
                UUID.randomUUID(), STUDENT_ID, ATTEMPT_ID, "SETTLED", "COMPLETED",
                false, 1, 0, INITIAL_EVENT, INITIAL_EVENT, -1, "OK", -1, -1, "OK"));
        assertThat(reconciler.reconcile(ATTEMPT_ID)).isFalse();

        accountingReturns(snapshot("SETTLED", 0, 1, INITIAL_EVENT, true, -1));
        assertThat(reconciler.reconcile(ATTEMPT_ID)).isFalse();

        accountingReturns(snapshot("SETTLED", 0, 1, INITIAL_EVENT, false, null));
        assertThat(reconciler.reconcile(ATTEMPT_ID)).isFalse();

        accountingReturns(snapshot("SETTLED", 1, 1, INITIAL_EVENT, false, -1));
        assertThat(reconciler.reconcile(ATTEMPT_ID)).isFalse();

        accountingReturns(new AccountingLifeOutcomeResponse(
                COURSE_ID, STUDENT_ID, ATTEMPT_ID, "SETTLED", "COMPLETED",
                false, 1, 0, INITIAL_EVENT, UUID.randomUUID(), -1, "OK", -1, -1, "OK"));
        assertThat(reconciler.reconcile(ATTEMPT_ID)).isFalse();

        accountingReturns(snapshot("SETTLED", 0, 2, INITIAL_EVENT, false, -1));
        assertThat(reconciler.reconcile(ATTEMPT_ID)).isFalse();

        accountingReturns(new AccountingLifeOutcomeResponse(
                COURSE_ID, STUDENT_ID, ATTEMPT_ID, "SETTLED", "COMPLETED",
                false, 1, 0, INITIAL_EVENT, INITIAL_EVENT, -1, "OK", 0, 0, "OK"));
        assertThat(reconciler.reconcile(ATTEMPT_ID)).isFalse();

        verify(reconciliations, never()).save(any());
    }

    @Test
    void reconcilesAdjustedRectificationAndRejectsStaleOrConflictingStoredVersions() {
        UUID outcomeEvent = UUID.randomUUID();
        when(revisions.findByAttemptIdOrderBySourceRevisionAsc(ATTEMPT_ID)).thenReturn(List.of(
                AttemptGradeRevisionEntity.builder().applicationStatus(AttemptGradeRectification.APPLIED).build()));
        when(propagations.findByAttemptIdOrderByResultRevisionAsc(ATTEMPT_ID)).thenReturn(List.of(
                AttemptResultPropagationEntity.builder()
                        .resultRevision(2)
                        .closureEventId(CLOSURE_ID)
                        .status(AttemptResultPropagationEntity.ADJUSTED)
                        .outcomeEventId(outcomeEvent)
                        .outcomeVersion(2)
                        .build()));
        when(reconciliations.findByAttemptIdOrderByOutcomeVersionDesc(ATTEMPT_ID)).thenReturn(List.of(
                AttemptLifeOutcomeReconciliationEntity.builder()
                        .resultRevision(1)
                        .outcomeVersion(2)
                        .build()));

        accountingReturns(snapshot("ADJUSTED", 2, 3, outcomeEvent, false, 0));
        assertThat(reconciler.reconcile(ATTEMPT_ID)).isTrue();

        when(reconciliations.findByAttemptIdOrderByOutcomeVersionDesc(ATTEMPT_ID)).thenReturn(List.of(
                AttemptLifeOutcomeReconciliationEntity.builder()
                        .resultRevision(2)
                        .outcomeVersion(4)
                        .correlationId(outcomeEvent)
                        .netLifeDelta(0)
                        .build()));
        assertThat(reconciler.reconcile(ATTEMPT_ID)).isFalse();

        accountingReturns(snapshot("ADJUSTED", 2, 4, outcomeEvent, false, 0));
        assertThat(reconciler.reconcile(ATTEMPT_ID)).isFalse();

        accountingReturns(snapshot("ADJUSTED", 2, 4, outcomeEvent, false, -1));
        assertThat(reconciler.reconcile(ATTEMPT_ID)).isFalse();
    }
}
