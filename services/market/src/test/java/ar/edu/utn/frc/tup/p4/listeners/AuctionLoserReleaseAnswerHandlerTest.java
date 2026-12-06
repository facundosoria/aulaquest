package ar.edu.utn.frc.tup.p4.listeners;

import ar.edu.utn.frc.tup.p4.entities.AuctionHoldReleaseObservationEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionSettlementStepEntity;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepType;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionHoldReleaseObservationRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionSettlementStepRepository;
import ar.edu.utn.frc.tup.p4.services.AuctionSettlementLedger;
import ar.edu.utn.frc.tup.p4.services.impl.AuctionLoserReleaseMetrics;
import ar.edu.utn.frc.tup.p4.services.impl.AuctionLoserReleaseMetrics.AnswerOutcome;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static ar.edu.utn.frc.tup.p4.support.TestOrganizations.ORG_A;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

/**
 * Unit coverage for {@link AuctionLoserReleaseAnswerHandler} (US #8397, Task
 * #8419): a release answer confirms the loser release step, a rejection of
 * our command fails it with no retry, and anything else changes nothing.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("AuctionLoserReleaseAnswerHandler")
class AuctionLoserReleaseAnswerHandlerTest {

    private static final long BID_ID = 11L;
    private static final long STEP_ID = 5L;
    private static final String HOLD_ID = "hld-1";
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 10, 22, 12, 0);

    @Mock
    private AuctionSettlementStepRepository steps;
    @Mock
    private AuctionSettlementLedger ledger;
    @Mock
    private AuctionHoldReleaseObservationRepository observations;
    @Mock
    private AuctionBidRepository bids;
    @Mock
    private AuctionSettlementStepEntity step;

    private SimpleMeterRegistry registry;
    private AuctionLoserReleaseAnswerHandler handler;

    @BeforeEach
    void setUp() {
        registry = new SimpleMeterRegistry();
        handler = new AuctionLoserReleaseAnswerHandler(steps, ledger, new AuctionLoserReleaseMetrics(registry),
                observations, bids,
                new ar.edu.utn.frc.tup.p4.services.impl.AuctionSettlementRetryPolicy(java.time.Duration.ofMinutes(5), 3),
                org.mockito.Mockito.mock(ar.edu.utn.frc.tup.p4.services.impl.AuctionSettlementCloser.class), Clock.fixed(NOW.toInstant(ZoneOffset.UTC), ZoneOffset.UTC));
    }

    private void releaseStep() {
        when(steps.findByOrganizationIdAndStepTypeAndBidId(ORG_A, AuctionSettlementStepType.LOSER_RELEASE, BID_ID))
                .thenReturn(Optional.of(step));
        lenient().when(step.getId()).thenReturn(STEP_ID);
    }

    private double count(AnswerOutcome outcome) {
        return registry.get(AuctionLoserReleaseMetrics.ANSWERS_METRIC)
                .tag(AuctionLoserReleaseMetrics.OUTCOME_TAG, outcome.name()).counter().count();
    }

    @Test
    @DisplayName("applyReleased: confirms a step whose release command was sent")
    void applyReleased_shouldConfirm_whenCommandWasSent() {
        UUID answer = UUID.randomUUID();
        releaseStep();
        when(step.isResolved()).thenReturn(false);
        when(step.getAttempts()).thenReturn(1);

        handler.applyReleased(ORG_A, BID_ID, HOLD_ID, answer, null);

        verify(ledger).markConfirmed(ORG_A, STEP_ID, answer);
        assertThat(count(AnswerOutcome.CONFIRMED)).isEqualTo(1);
    }

    @Test
    @DisplayName("applyReleased: Accounting released first; the step is confirmed and no release is sent")
    void applyReleased_shouldRecordAttemptThenConfirm_whenAccountingReleasedOnItsOwn() {
        UUID answer = UUID.randomUUID();
        releaseStep();
        when(step.isResolved()).thenReturn(false);
        when(step.getAttempts()).thenReturn(0);

        handler.applyReleased(ORG_A, BID_ID, HOLD_ID, answer, null);

        InOrder order = inOrder(ledger);
        order.verify(ledger).recordAttempt(ORG_A, STEP_ID, answer, null);
        order.verify(ledger).markConfirmed(ORG_A, STEP_ID, answer);
        assertThat(count(AnswerOutcome.CONFIRMED_BY_ACCOUNTING)).isEqualTo(1);
    }

    @Test
    @DisplayName("applyReleased: an already confirmed step is left as it is")
    void applyReleased_shouldChangeNothing_whenStepIsAlreadyConfirmed() {
        releaseStep();
        when(step.isResolved()).thenReturn(true);

        handler.applyReleased(ORG_A, BID_ID, HOLD_ID, UUID.randomUUID(), null);

        verifyNoInteractions(ledger);
        assertThat(count(AnswerOutcome.DUPLICATE)).isEqualTo(1);
    }

    @Test
    @DisplayName("applyReleased: locks the bid first, then stores the observation even without a step")
    void applyReleased_shouldLockBidThenStoreObservation_whenStepDoesNotExistYet() {
        when(steps.findByOrganizationIdAndStepTypeAndBidId(ORG_A, AuctionSettlementStepType.LOSER_RELEASE, BID_ID))
                .thenReturn(Optional.empty());
        UUID answer = UUID.randomUUID();

        handler.applyReleased(ORG_A, BID_ID, HOLD_ID, answer, "ACCOUNT_DEACTIVATED");

        InOrder order = inOrder(bids, observations, steps);
        order.verify(bids).findByOrganizationIdAndIdForUpdate(ORG_A, BID_ID);
        order.verify(observations).insertIfAbsent(ORG_A, HOLD_ID, BID_ID, answer, "ACCOUNT_DEACTIVATED", NOW);
        order.verify(steps).findByOrganizationIdAndStepTypeAndBidId(ORG_A, AuctionSettlementStepType.LOSER_RELEASE,
                BID_ID);
    }

    @Test
    @DisplayName("applyReleased: a release with no hold id stores no observation")
    void applyReleased_shouldNotStoreObservation_whenHoldIdIsNull() {
        when(steps.findByOrganizationIdAndStepTypeAndBidId(ORG_A, AuctionSettlementStepType.LOSER_RELEASE, BID_ID))
                .thenReturn(Optional.empty());

        handler.applyReleased(ORG_A, BID_ID, null, UUID.randomUUID(), null);

        verify(observations, never()).insertIfAbsent(any(), any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("applyReleased: a bid with no loser release step is ignored")
    void applyReleased_shouldIgnore_whenBidHasNoReleaseStep() {
        when(steps.findByOrganizationIdAndStepTypeAndBidId(ORG_A, AuctionSettlementStepType.LOSER_RELEASE, BID_ID))
                .thenReturn(Optional.empty());

        handler.applyReleased(ORG_A, BID_ID, HOLD_ID, UUID.randomUUID(), null);

        verifyNoInteractions(ledger);
        assertThat(count(AnswerOutcome.IGNORED)).isEqualTo(1);
    }

    @Test
    @DisplayName("applyRejected: the rejection of our command fails the step with the reason and no retry")
    void applyRejected_shouldMarkFailedWithoutRetry_whenItAnswersOurCommand() {
        UUID command = UUID.randomUUID();
        UUID answer = UUID.randomUUID();
        releaseStep();
        when(step.isResolved()).thenReturn(false);
        when(step.getCommandEventId()).thenReturn(command);

        handler.applyRejected(ORG_A, BID_ID, answer, command.toString(), "HOLD_NOT_FOUND", "unknown hold");

        verify(ledger).markFailed(ORG_A, STEP_ID, "HOLD_NOT_FOUND: unknown hold", answer, null);
        assertThat(count(AnswerOutcome.REJECTED)).isEqualTo(1);
    }

    @Test
    @DisplayName("applyRejected: a rejection with no detail still fails the step with a reason")
    void applyRejected_shouldUseDefaultReason_whenRejectionHasNone() {
        UUID command = UUID.randomUUID();
        UUID answer = UUID.randomUUID();
        releaseStep();
        when(step.isResolved()).thenReturn(false);
        when(step.getCommandEventId()).thenReturn(command);

        handler.applyRejected(ORG_A, BID_ID, answer, command.toString(), null, null);

        verify(ledger).markFailed(ORG_A, STEP_ID, "HOLD_RELEASE_REJECTED", answer, NOW.plusMinutes(5));
    }

    @Test
    @DisplayName("applyRejected: the rejection of another command never fails the step")
    void applyRejected_shouldIgnore_whenItAnswersAnotherCommand() {
        releaseStep();
        when(step.isResolved()).thenReturn(false);
        when(step.getCommandEventId()).thenReturn(UUID.randomUUID());

        handler.applyRejected(ORG_A, BID_ID, UUID.randomUUID(), UUID.randomUUID().toString(), "X", "y");

        verifyNoInteractions(ledger);
        assertThat(count(AnswerOutcome.IGNORED)).isEqualTo(1);
    }

    @Test
    @DisplayName("applyRejected: a late rejection after the confirmation changes nothing")
    void applyRejected_shouldChangeNothing_whenStepIsAlreadyConfirmed() {
        releaseStep();
        when(step.isResolved()).thenReturn(true);

        handler.applyRejected(ORG_A, BID_ID, UUID.randomUUID(), UUID.randomUUID().toString(), "X", "y");

        verifyNoMoreInteractions(ledger);
        assertThat(count(AnswerOutcome.DUPLICATE)).isEqualTo(1);
    }

    @Test
    @DisplayName("applyRejected: a bid with no loser release step is ignored")
    void applyRejected_shouldIgnore_whenBidHasNoReleaseStep() {
        when(steps.findByOrganizationIdAndStepTypeAndBidId(ORG_A, AuctionSettlementStepType.LOSER_RELEASE, BID_ID))
                .thenReturn(Optional.empty());

        handler.applyRejected(ORG_A, BID_ID, UUID.randomUUID(), UUID.randomUUID().toString(), "X", "y");

        verifyNoInteractions(ledger);
        assertThat(count(AnswerOutcome.IGNORED)).isEqualTo(1);
    }

    @Test
    @DisplayName("applyExpired: locks the bid, stores the observation with the expiry reason and confirms the step")
    void applyExpired_shouldObserveWithExpiryReasonAndConfirm_whenCommandWasSent() {
        UUID answer = UUID.randomUUID();
        releaseStep();
        when(step.isResolved()).thenReturn(false);
        when(step.getAttempts()).thenReturn(1);

        handler.applyExpired(ORG_A, BID_ID, HOLD_ID, answer);

        InOrder order = inOrder(bids, observations, ledger);
        order.verify(bids).findByOrganizationIdAndIdForUpdate(ORG_A, BID_ID);
        order.verify(observations).insertIfAbsent(ORG_A, HOLD_ID, BID_ID, answer,
                AuctionHoldReleaseObservationEntity.EXPIRED_REASON, NOW);
        order.verify(ledger).markConfirmed(ORG_A, STEP_ID, answer);
        assertThat(count(AnswerOutcome.CONFIRMED)).isEqualTo(1);
    }

    @Test
    @DisplayName("applyExpired: an expiry before any command confirms the step with a synthetic attempt")
    void applyExpired_shouldRecordAttemptThenConfirm_whenNoCommandWasSent() {
        UUID answer = UUID.randomUUID();
        releaseStep();
        when(step.isResolved()).thenReturn(false);
        when(step.getAttempts()).thenReturn(0);

        handler.applyExpired(ORG_A, BID_ID, HOLD_ID, answer);

        InOrder order = inOrder(ledger);
        order.verify(ledger).recordAttempt(ORG_A, STEP_ID, answer, null);
        order.verify(ledger).markConfirmed(ORG_A, STEP_ID, answer);
        assertThat(count(AnswerOutcome.CONFIRMED_BY_ACCOUNTING)).isEqualTo(1);
    }

    @Test
    @DisplayName("applyExpired: an expiry before the step exists is kept as an observation only")
    void applyExpired_shouldOnlyObserve_whenStepDoesNotExistYet() {
        when(steps.findByOrganizationIdAndStepTypeAndBidId(ORG_A, AuctionSettlementStepType.LOSER_RELEASE, BID_ID))
                .thenReturn(Optional.empty());
        UUID answer = UUID.randomUUID();

        handler.applyExpired(ORG_A, BID_ID, HOLD_ID, answer);

        verify(observations).insertIfAbsent(ORG_A, HOLD_ID, BID_ID, answer,
                AuctionHoldReleaseObservationEntity.EXPIRED_REASON, NOW);
        verifyNoInteractions(ledger);
        assertThat(count(AnswerOutcome.IGNORED)).isEqualTo(1);
    }
}
