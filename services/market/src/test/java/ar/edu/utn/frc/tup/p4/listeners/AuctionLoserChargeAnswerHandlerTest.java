package ar.edu.utn.frc.tup.p4.listeners;

import ar.edu.utn.frc.tup.p4.entities.AuctionSettlementStepEntity;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepType;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionSettlementStepRepository;
import ar.edu.utn.frc.tup.p4.services.AuctionSettlementLedger;
import ar.edu.utn.frc.tup.p4.services.impl.AuctionLoserChargeMetrics;
import ar.edu.utn.frc.tup.p4.services.impl.AuctionLoserChargeMetrics.AnswerOutcome;
import ar.edu.utn.frc.tup.p4.services.impl.AuctionSettlementCloser;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

import static ar.edu.utn.frc.tup.p4.support.TestOrganizations.ORG_A;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Unit coverage for {@link AuctionLoserChargeAnswerHandler} (DEC-048, design
 * D5): the confirmation of our charge confirms the {@code LOSER_CHARGE} step,
 * a rejection or the end of the hold fails it for good, and both try to
 * close the auction. Answers to another step, or repeated ones, change
 * nothing.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("AuctionLoserChargeAnswerHandler")
class AuctionLoserChargeAnswerHandlerTest {

    private static final long BID_ID = 12L;
    private static final long STEP_ID = 6L;
    private static final UUID AUCTION_ID = UUID.fromString("0b0e0f7a-3c42-4f3e-9c55-0d8f1c2b7a10");
    private static final String HOLD_ID = "hld-loser";
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 4, 12, 0);

    @Mock
    private AuctionBidRepository bids;
    @Mock
    private AuctionSettlementStepRepository steps;
    @Mock
    private AuctionSettlementLedger ledger;
    @Mock
    private AuctionSettlementCloser closer;

    private SimpleMeterRegistry registry;
    private AuctionLoserChargeAnswerHandler handler;

    @BeforeEach
    void setUp() {
        registry = new SimpleMeterRegistry();
        handler = new AuctionLoserChargeAnswerHandler(bids, steps, ledger, closer,
                new AuctionLoserChargeMetrics(registry));
    }

    private AuctionSettlementStepEntity charge() {
        AuctionSettlementStepEntity step = AuctionSettlementStepEntity.pending(ORG_A, AUCTION_ID,
                AuctionSettlementStepType.LOSER_CHARGE, BID_ID, HOLD_ID, NOW);
        ReflectionTestUtils.setField(step, "id", STEP_ID);
        when(steps.findByOrganizationIdAndStepTypeAndBidId(ORG_A, AuctionSettlementStepType.LOSER_CHARGE, BID_ID))
                .thenReturn(Optional.of(step));
        return step;
    }

    private UUID sent(AuctionSettlementStepEntity step) {
        UUID command = UUID.randomUUID();
        step.recordAttempt(command, NOW.plusMinutes(5), NOW);
        return command;
    }

    private void noCharge() {
        when(steps.findByOrganizationIdAndStepTypeAndBidId(ORG_A, AuctionSettlementStepType.LOSER_CHARGE, BID_ID))
                .thenReturn(Optional.empty());
    }

    private double count(AnswerOutcome outcome) {
        return registry.get(AuctionLoserChargeMetrics.ANSWERS_METRIC)
                .tag(AuctionLoserChargeMetrics.OUTCOME_TAG, outcome.name()).counter().count();
    }

    @Test
    @DisplayName("applyHoldConfirmed: the confirmation of our charge confirms the step, then tries to close")
    void applyHoldConfirmed_shouldConfirmAndClose_whenItAnswersTheCharge() {
        AuctionSettlementStepEntity step = charge();
        UUID command = sent(step);
        UUID answer = UUID.randomUUID();

        handler.applyHoldConfirmed(ORG_A, BID_ID, HOLD_ID, answer, command.toString());

        InOrder order = inOrder(bids, steps, ledger, closer);
        order.verify(bids).findByOrganizationIdAndIdForUpdate(ORG_A, BID_ID);
        order.verify(steps).findByOrganizationIdAndStepTypeAndBidId(ORG_A, AuctionSettlementStepType.LOSER_CHARGE,
                BID_ID);
        order.verify(ledger).markConfirmed(ORG_A, STEP_ID, answer);
        order.verify(closer).closeIfSettled(AUCTION_ID);
        assertThat(count(AnswerOutcome.CONFIRMED)).isEqualTo(1);
    }

    @Test
    @DisplayName("applyHoldConfirmed: a bid with no charge, such as the winner, is ignored")
    void applyHoldConfirmed_shouldIgnore_whenTheBidHasNoCharge() {
        noCharge();

        handler.applyHoldConfirmed(ORG_A, BID_ID, HOLD_ID, UUID.randomUUID(), UUID.randomUUID().toString());

        verifyNoInteractions(ledger, closer);
        assertThat(count(AnswerOutcome.IGNORED)).isEqualTo(1);
    }

    @Test
    @DisplayName("applyHoldConfirmed: a confirmation of another command never confirms the charge")
    void applyHoldConfirmed_shouldIgnore_whenItAnswersAnotherCommand() {
        sent(charge());

        handler.applyHoldConfirmed(ORG_A, BID_ID, HOLD_ID, UUID.randomUUID(), UUID.randomUUID().toString());

        verifyNoInteractions(ledger, closer);
        assertThat(count(AnswerOutcome.IGNORED)).isEqualTo(1);
    }

    @Test
    @DisplayName("applyHoldConfirmed: a confirmation of another hold never confirms the charge")
    void applyHoldConfirmed_shouldIgnore_whenItNamesAnotherHold() {
        UUID command = sent(charge());

        handler.applyHoldConfirmed(ORG_A, BID_ID, "hld-other", UUID.randomUUID(), command.toString());

        verifyNoInteractions(ledger, closer);
        assertThat(count(AnswerOutcome.IGNORED)).isEqualTo(1);
    }

    @Test
    @DisplayName("applyHoldConfirmed: a repeated confirmation leaves the confirmed charge as it is")
    void applyHoldConfirmed_shouldChangeNothing_whenAlreadyConfirmed() {
        AuctionSettlementStepEntity step = charge();
        UUID command = sent(step);
        step.markConfirmed(UUID.randomUUID(), NOW);

        handler.applyHoldConfirmed(ORG_A, BID_ID, HOLD_ID, UUID.randomUUID(), command.toString());

        verifyNoInteractions(ledger, closer);
        assertThat(count(AnswerOutcome.DUPLICATE)).isEqualTo(1);
    }

    @Test
    @DisplayName("applyHoldConfirmed: a late confirmation of our charge confirms it even after it failed")
    void applyHoldConfirmed_shouldConfirmLate_whenTheSentChargeFailedMeanwhile() {
        AuctionSettlementStepEntity step = charge();
        UUID command = sent(step);
        step.markFailed("RETRIES_EXHAUSTED: NO_ANSWER", null, null, NOW);
        UUID answer = UUID.randomUUID();

        handler.applyHoldConfirmed(ORG_A, BID_ID, HOLD_ID, answer, command.toString());

        verify(ledger).markConfirmed(ORG_A, STEP_ID, answer);
        verify(closer).closeIfSettled(AUCTION_ID);
        assertThat(count(AnswerOutcome.CONFIRMED_LATE)).isEqualTo(1);
    }

    @Test
    @DisplayName("applyConfirmRejected: the rejection of our charge fails it for good, then tries to close")
    void applyConfirmRejected_shouldFailWithoutRetryAndClose_whenItAnswersTheCharge() {
        UUID command = sent(charge());
        UUID answer = UUID.randomUUID();

        handler.applyConfirmRejected(ORG_A, BID_ID, answer, command.toString(), "HOLD_EXPIRED", "gone");

        InOrder order = inOrder(bids, ledger, closer);
        order.verify(bids).findByOrganizationIdAndIdForUpdate(ORG_A, BID_ID);
        order.verify(ledger).markFailed(ORG_A, STEP_ID, "HOLD_EXPIRED: gone", answer, null);
        order.verify(closer).closeIfSettled(AUCTION_ID);
        assertThat(count(AnswerOutcome.REJECTED)).isEqualTo(1);
    }

    @Test
    @DisplayName("applyConfirmRejected: a rejection with no reason still fails the charge with one")
    void applyConfirmRejected_shouldUseDefaultReason_whenRejectionHasNone() {
        UUID command = sent(charge());
        UUID answer = UUID.randomUUID();

        handler.applyConfirmRejected(ORG_A, BID_ID, answer, command.toString(), null, null);

        verify(ledger).markFailed(ORG_A, STEP_ID, AuctionLoserChargeAnswerHandler.DEFAULT_REJECTION, answer, null);
    }

    @Test
    @DisplayName("applyConfirmRejected: a repeated rejection leaves the failed charge as it is")
    void applyConfirmRejected_shouldChangeNothing_whenAlreadyFailed() {
        AuctionSettlementStepEntity step = charge();
        UUID command = sent(step);
        step.markFailed("HOLD_EXPIRED: gone", UUID.randomUUID(), null, NOW);

        handler.applyConfirmRejected(ORG_A, BID_ID, UUID.randomUUID(), command.toString(), "HOLD_EXPIRED", "gone");

        verifyNoInteractions(ledger, closer);
        assertThat(count(AnswerOutcome.DUPLICATE)).isEqualTo(1);
    }

    @Test
    @DisplayName("applyConfirmRejected: the rejection of another command never fails the charge")
    void applyConfirmRejected_shouldIgnore_whenItAnswersAnotherCommand() {
        sent(charge());

        handler.applyConfirmRejected(ORG_A, BID_ID, UUID.randomUUID(), UUID.randomUUID().toString(),
                "HOLD_EXPIRED", null);

        verifyNoInteractions(ledger, closer);
        assertThat(count(AnswerOutcome.IGNORED)).isEqualTo(1);
    }

    @Test
    @DisplayName("applyConfirmRejected: a bid with no charge, such as the winner, is ignored")
    void applyConfirmRejected_shouldIgnore_whenTheBidHasNoCharge() {
        noCharge();

        handler.applyConfirmRejected(ORG_A, BID_ID, UUID.randomUUID(), UUID.randomUUID().toString(),
                "HOLD_EXPIRED", null);

        verifyNoInteractions(ledger, closer);
        assertThat(count(AnswerOutcome.IGNORED)).isEqualTo(1);
    }

    @ParameterizedTest
    @ValueSource(strings = {"HOLD_EXPIRED", "HOLD_RELEASED"})
    @DisplayName("applyHoldEnded: the end of the hold fails a sent charge for good, then tries to close")
    void applyHoldEnded_shouldFailASentCharge(String cause) {
        sent(charge());
        UUID answer = UUID.randomUUID();

        handler.applyHoldEnded(ORG_A, BID_ID, HOLD_ID, answer, cause);

        verify(ledger).markFailed(ORG_A, STEP_ID, cause, answer, null);
        verify(closer).closeIfSettled(AUCTION_ID);
        assertThat(count(AnswerOutcome.HOLD_ENDED)).isEqualTo(1);
    }

    @Test
    @DisplayName("applyHoldEnded: the end of the hold fails a charge not sent yet, so it is never sent")
    void applyHoldEnded_shouldFailAnUnsentCharge() {
        charge();
        UUID answer = UUID.randomUUID();

        handler.applyHoldEnded(ORG_A, BID_ID, HOLD_ID, answer, "HOLD_EXPIRED");

        verify(ledger).markFailed(ORG_A, STEP_ID, "HOLD_EXPIRED", answer, null);
        verify(closer).closeIfSettled(AUCTION_ID);
    }

    @Test
    @DisplayName("applyHoldEnded: a charge already confirmed is never failed")
    void applyHoldEnded_shouldChangeNothing_whenTheChargeIsConfirmed() {
        AuctionSettlementStepEntity step = charge();
        sent(step);
        step.markConfirmed(UUID.randomUUID(), NOW);

        handler.applyHoldEnded(ORG_A, BID_ID, HOLD_ID, UUID.randomUUID(), "HOLD_RELEASED");

        verifyNoInteractions(ledger, closer);
        assertThat(count(AnswerOutcome.DUPLICATE)).isEqualTo(1);
    }

    @Test
    @DisplayName("applyHoldEnded: a charge already failed keeps its first reason")
    void applyHoldEnded_shouldChangeNothing_whenTheChargeAlreadyFailed() {
        AuctionSettlementStepEntity step = charge();
        sent(step);
        step.markFailed("HOLD_EXPIRED: gone", UUID.randomUUID(), null, NOW);

        handler.applyHoldEnded(ORG_A, BID_ID, HOLD_ID, UUID.randomUUID(), "HOLD_EXPIRED");

        verifyNoInteractions(ledger, closer);
        assertThat(count(AnswerOutcome.DUPLICATE)).isEqualTo(1);
    }

    @Test
    @DisplayName("applyHoldEnded: the end of another hold never fails the charge")
    void applyHoldEnded_shouldIgnore_whenItNamesAnotherHold() {
        sent(charge());

        handler.applyHoldEnded(ORG_A, BID_ID, "hld-other", UUID.randomUUID(), "HOLD_EXPIRED");

        verifyNoInteractions(ledger, closer);
        assertThat(count(AnswerOutcome.IGNORED)).isEqualTo(1);
    }

    @Test
    @DisplayName("applyHoldEnded: a bid with no charge is ignored")
    void applyHoldEnded_shouldIgnore_whenTheBidHasNoCharge() {
        noCharge();

        handler.applyHoldEnded(ORG_A, BID_ID, HOLD_ID, UUID.randomUUID(), "HOLD_EXPIRED");

        verifyNoInteractions(ledger, closer);
        assertThat(count(AnswerOutcome.IGNORED)).isEqualTo(1);
    }
}
