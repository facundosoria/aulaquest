package ar.edu.utn.frc.tup.p4.listeners;

import ar.edu.utn.frc.tup.p4.entities.AuctionBidEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionSettlementStepEntity;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepType;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionSettlementStepRepository;
import ar.edu.utn.frc.tup.p4.services.AuctionSettlementLedger;
import ar.edu.utn.frc.tup.p4.services.impl.AuctionItemDeliveryDispatcher;
import ar.edu.utn.frc.tup.p4.services.impl.AuctionWinnerSettlementMetrics;
import ar.edu.utn.frc.tup.p4.services.impl.AuctionWinnerSettlementMetrics.AnswerOutcome;
import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.services.AiCreditOrderService;
import ar.edu.utn.frc.tup.p4.services.impl.AuctionSettlementCloser;
import ar.edu.utn.frc.tup.p4.services.impl.AuctionSettlementRetryPolicy;
import ar.edu.utn.frc.tup.p4.services.impl.SettlingAuctionCanceller;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Unit coverage for {@link AuctionWinnerSettlementAnswerHandler} (US #8397,
 * Task #8418): the guards of each answer. The end-to-end flow runs in the H2
 * acceptance test.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("AuctionWinnerSettlementAnswerHandler")
class AuctionWinnerSettlementAnswerHandlerTest {

    private static final long BID_ID = 11L;
    private static final long LEDGER_STEP_ID = 5L;
    private static final long ITEM_STEP_ID = 6L;
    private static final UUID COMMAND = UUID.fromString("5a1d2f10-7c0b-4f6e-9a55-1d2e3f4a5b6c");
    private static final UUID ORG = TestOrganizations.ORG_A;
    private static final UUID AUCTION_ID = UUID.fromString("0f6b2f6e-2b0c-4a43-8a64-0c2d1f1f7a10");

    @Mock private AuctionBidRepository bids;
    @Mock private AuctionRepository auctions;
    @Mock private AuctionSettlementStepRepository steps;
    @Mock private AuctionSettlementLedger ledger;
    @Mock private AuctionItemDeliveryDispatcher itemDelivery;
    @Mock private AuctionBidEntity bid;
    @Mock private AuctionSettlementStepEntity ledgerStep;
    @Mock private AuctionSettlementStepEntity itemStep;
    @Mock private AuctionSettlementCloser closer;
    @Mock private AiCreditOrderService aiCreditOrderService;
    @Mock private SettlingAuctionCanceller canceller;

    private SimpleMeterRegistry registry;
    private AuctionWinnerSettlementAnswerHandler handler;
    private AuctionEntity auction;

    @BeforeEach
    void setUp() {
        registry = new SimpleMeterRegistry();
        handler = new AuctionWinnerSettlementAnswerHandler(bids, auctions, steps, ledger, itemDelivery,
                new AuctionWinnerSettlementMetrics(registry),
                new AuctionSettlementRetryPolicy(java.time.Duration.ofMinutes(5), 3),
                closer, java.time.Clock.systemUTC(), aiCreditOrderService, canceller);
        auction = new AuctionEntity();
        ReflectionTestUtils.setField(auction, "id", AUCTION_ID);
        auction.setOrganizationId(ORG);
        ReflectionTestUtils.setField(auction, "winnerBidId", BID_ID);
        auction.setStatus(AuctionStatus.CONFIRMING_LEDGER);
        lenient().when(bid.getId()).thenReturn(BID_ID);
        lenient().when(bid.getAuctionId()).thenReturn(AUCTION_ID);
        lenient().when(bid.getHoldId()).thenReturn("hld-1");
        lenient().when(bids.findByOrganizationIdAndIdForUpdate(ORG, BID_ID)).thenReturn(Optional.of(bid));
        lenient().when(auctions.findById(AUCTION_ID)).thenReturn(Optional.of(auction));
        lenient().when(steps.findByOrganizationIdAndStepTypeAndBidId(ORG, AuctionSettlementStepType.LEDGER_CONFIRM, BID_ID))
                .thenReturn(Optional.of(ledgerStep));
        lenient().when(steps.findByOrganizationIdAndStepTypeAndBidId(ORG, AuctionSettlementStepType.ITEM_CREDIT, BID_ID))
                .thenReturn(Optional.of(itemStep));
        lenient().when(ledgerStep.getId()).thenReturn(LEDGER_STEP_ID);
        lenient().when(ledgerStep.getStepType()).thenReturn(AuctionSettlementStepType.LEDGER_CONFIRM);
        lenient().when(ledgerStep.getAttempts()).thenReturn(1);
        lenient().when(ledgerStep.getCommandEventId()).thenReturn(COMMAND);
        lenient().when(itemStep.getId()).thenReturn(ITEM_STEP_ID);
        lenient().when(itemStep.getStepType()).thenReturn(AuctionSettlementStepType.ITEM_CREDIT);
        lenient().when(itemStep.getAttempts()).thenReturn(1);
    }

    private double count(AuctionSettlementStepType step, AnswerOutcome outcome) {
        return registry.get(AuctionWinnerSettlementMetrics.ANSWERS_METRIC)
                .tag(AuctionWinnerSettlementMetrics.STEP_TAG, step.name())
                .tag(AuctionWinnerSettlementMetrics.OUTCOME_TAG, outcome.name()).counter().count();
    }

    @Test
    @DisplayName("applyHoldConfirmed: confirms the charge, moves on and records the prize command as the item attempt")
    void applyHoldConfirmed_shouldConfirmChargeAndRecordTheItemAttempt() {
        UUID answer = UUID.randomUUID();
        UUID itemCommand = UUID.randomUUID();
        when(itemDelivery.dispatch(auction, bid)).thenReturn(Optional.of(itemCommand));

        handler.applyHoldConfirmed(ORG, BID_ID, "hld-1", answer, COMMAND.toString());

        InOrder order = inOrder(ledger, auctions);
        order.verify(ledger).markConfirmed(ORG, LEDGER_STEP_ID, answer);
        order.verify(auctions).saveAndFlush(auction);
        order.verify(ledger).recordAttempt(eq(ORG), eq(ITEM_STEP_ID), eq(itemCommand),
                any(java.time.LocalDateTime.class));
        assertThat(auction.getStatus()).isEqualTo(AuctionStatus.CREDITING_ITEM);
        assertThat(count(AuctionSettlementStepType.LEDGER_CONFIRM, AnswerOutcome.CONFIRMED)).isEqualTo(1);
    }

    @Test
    @DisplayName("applyHoldConfirmed: for AI credits, requests delivery through AiCreditOrderService, marks step confirmed and transitions to RELEASING_LOSERS")
    void applyHoldConfirmed_shouldDeliverAiCreditsAndConfirm() {
        UUID answer = UUID.randomUUID();
        auction.setItemSnapshot(AuctionItemSnapshot.builder()
                .itemType(ItemType.AI_CREDITS).creditsQuantity(50)
                .templateId("tpl-ai-credits").itemName("AI Credits").build());

        when(bid.getHoldOrderId()).thenReturn(AUCTION_ID);
        when(bid.getAmount()).thenReturn(new java.math.BigDecimal("150.00"));

        handler.applyHoldConfirmed(ORG, BID_ID, "hld-1", answer, COMMAND.toString());

        verify(ledger).markConfirmed(ORG, LEDGER_STEP_ID, answer);
        verify(aiCreditOrderService).scheduleDelivery(AUCTION_ID, "hld-1",
                new ar.edu.utn.frc.tup.p4.models.AiCreditCharge(AUCTION_ID.toString(),
                        new java.math.BigDecimal("150.00")));
        verify(ledger).markConfirmed(ORG, ITEM_STEP_ID, null);
        assertThat(auction.getStatus()).isEqualTo(AuctionStatus.RELEASING_LOSERS);
        verify(closer).closeIfSettled(AUCTION_ID);
        assertThat(count(AuctionSettlementStepType.ITEM_CREDIT, AnswerOutcome.CONFIRMED)).isEqualTo(1);
    }

    @Test
    @DisplayName("applyHoldConfirmed: a prize that cannot be delivered fails the item step and the auction")
    void applyHoldConfirmed_shouldFailTheSettlement_whenThePrizeIsNotDeliverable() {
        when(itemDelivery.dispatch(auction, bid)).thenReturn(Optional.empty());

        handler.applyHoldConfirmed(ORG, BID_ID, "hld-1", UUID.randomUUID(), COMMAND.toString());

        verify(ledger).markFailed(ORG, ITEM_STEP_ID, AuctionWinnerSettlementAnswerHandler.ITEM_NOT_DELIVERABLE_ERROR,
                null, null);
        verify(ledger, never()).recordAttempt(eq(ORG), any(), any(), any());
        assertThat(auction.getStatus()).isEqualTo(AuctionStatus.FAILED_SETTLEMENT);
        assertThat(count(AuctionSettlementStepType.ITEM_CREDIT, AnswerOutcome.NOT_DELIVERABLE)).isEqualTo(1);
    }

    @Test
    @DisplayName("applyHoldConfirmed: with no item step to deliver through, the transaction is refused")
    void applyHoldConfirmed_shouldRefuse_whenTheItemStepIsMissing() {
        when(steps.findByOrganizationIdAndStepTypeAndBidId(ORG, AuctionSettlementStepType.ITEM_CREDIT, BID_ID))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> handler.applyHoldConfirmed(ORG, BID_ID, "hld-1", UUID.randomUUID(), COMMAND.toString()))
                .isInstanceOf(IllegalStateException.class);

        verifyNoInteractions(itemDelivery);
    }

    @Test
    @DisplayName("applyHoldConfirmed: a bid that is not the auction's winner is ignored")
    void applyHoldConfirmed_shouldIgnore_whenTheBidIsNotTheWinner() {
        ReflectionTestUtils.setField(auction, "winnerBidId", 99L);

        handler.applyHoldConfirmed(ORG, BID_ID, "hld-1", UUID.randomUUID(), COMMAND.toString());

        verifyNoInteractions(ledger, itemDelivery);
        assertThat(count(AuctionSettlementStepType.LEDGER_CONFIRM, AnswerOutcome.IGNORED)).isEqualTo(1);
    }

    @Test
    @DisplayName("applyHoldConfirmed: an unknown bid is ignored")
    void applyHoldConfirmed_shouldIgnore_whenTheBidDoesNotExist() {
        when(bids.findByOrganizationIdAndIdForUpdate(ORG, BID_ID)).thenReturn(Optional.empty());

        handler.applyHoldConfirmed(ORG, BID_ID, "hld-1", UUID.randomUUID(), COMMAND.toString());

        verifyNoInteractions(ledger, itemDelivery);
        assertThat(count(AuctionSettlementStepType.LEDGER_CONFIRM, AnswerOutcome.IGNORED)).isEqualTo(1);
    }

    @Test
    @DisplayName("applyHoldConfirmed: a step that never sent its command is not confirmed by an unsolicited answer")
    void applyHoldConfirmed_shouldIgnore_whenNoCommandWasSent() {
        when(ledgerStep.getAttempts()).thenReturn(0);
        when(ledgerStep.getCommandEventId()).thenReturn(null);

        handler.applyHoldConfirmed(ORG, BID_ID, "hld-1", UUID.randomUUID(), COMMAND.toString());

        verifyNoInteractions(ledger, itemDelivery);
        assertThat(count(AuctionSettlementStepType.LEDGER_CONFIRM, AnswerOutcome.IGNORED)).isEqualTo(1);
    }

    @Test
    @DisplayName("applyHoldConfirmed: a confirmation naming another hold neither confirms nor delivers")
    void applyHoldConfirmed_shouldIgnore_whenTheHoldIsNotTheWinners() {
        handler.applyHoldConfirmed(ORG, BID_ID, "hld-other", UUID.randomUUID(), COMMAND.toString());

        verifyNoInteractions(ledger, itemDelivery);
        assertThat(auction.getStatus()).isEqualTo(AuctionStatus.CONFIRMING_LEDGER);
        assertThat(count(AuctionSettlementStepType.LEDGER_CONFIRM, AnswerOutcome.IGNORED)).isEqualTo(1);
    }

    @Test
    @DisplayName("applyHoldConfirmed: a confirmation correlated to another command neither confirms nor delivers")
    void applyHoldConfirmed_shouldIgnore_whenTheCorrelationIsNotTheChargeCommand() {
        handler.applyHoldConfirmed(ORG, BID_ID, "hld-1", UUID.randomUUID(), UUID.randomUUID().toString());

        verifyNoInteractions(ledger, itemDelivery);
        assertThat(auction.getStatus()).isEqualTo(AuctionStatus.CONFIRMING_LEDGER);
        assertThat(count(AuctionSettlementStepType.LEDGER_CONFIRM, AnswerOutcome.IGNORED)).isEqualTo(1);
    }

    @Test
    @DisplayName("applyHoldConfirmed: an already confirmed charge is a duplicate")
    void applyHoldConfirmed_shouldCountADuplicate_whenAlreadyConfirmed() {
        when(ledgerStep.isResolved()).thenReturn(true);

        handler.applyHoldConfirmed(ORG, BID_ID, "hld-1", UUID.randomUUID(), COMMAND.toString());

        verifyNoInteractions(ledger, itemDelivery);
        assertThat(count(AuctionSettlementStepType.LEDGER_CONFIRM, AnswerOutcome.DUPLICATE)).isEqualTo(1);
    }

    @Test
    @DisplayName("applyHoldConfirmed: a confirmation after the settlement failed is recorded without moving the auction")
    void applyHoldConfirmed_shouldRecordWithoutMoving_whenTheAuctionAlreadyFailed() {
        auction.setStatus(AuctionStatus.FAILED_SETTLEMENT);
        UUID answer = UUID.randomUUID();

        handler.applyHoldConfirmed(ORG, BID_ID, "hld-1", answer, COMMAND.toString());

        verify(ledger).markConfirmed(ORG, LEDGER_STEP_ID, answer);
        verifyNoInteractions(itemDelivery);
        assertThat(auction.getStatus()).isEqualTo(AuctionStatus.FAILED_SETTLEMENT);
        assertThat(count(AuctionSettlementStepType.LEDGER_CONFIRM, AnswerOutcome.CONFIRMED_OUT_OF_STATE))
                .isEqualTo(1);
    }

    @Test
    @DisplayName("applyConfirmRejected: fails the charge and the auction when it answers the current command")
    void applyConfirmRejected_shouldFailTheSettlement_whenItAnswersTheCurrentCommand() {
        UUID command = UUID.randomUUID();
        UUID answer = UUID.randomUUID();
        when(ledgerStep.getCommandEventId()).thenReturn(command);

        handler.applyConfirmRejected(ORG, BID_ID, answer, command.toString(), "HOLD_EXPIRED", "gone");

        verify(ledger).markFailed(ORG, LEDGER_STEP_ID, "HOLD_EXPIRED: gone", answer, null);
        assertThat(auction.getStatus()).isEqualTo(AuctionStatus.FAILED_SETTLEMENT);
        assertThat(count(AuctionSettlementStepType.LEDGER_CONFIRM, AnswerOutcome.FAILED)).isEqualTo(1);
    }

    @Test
    @DisplayName("applyConfirmRejected: an archive pending on the auction cancels it instead of failing it (#14266)")
    void applyConfirmRejected_shouldCancelTheAuction_whenCancelPending() {
        UUID answer = UUID.randomUUID();
        auction.markCancelPending();

        handler.applyConfirmRejected(ORG, BID_ID, answer, COMMAND.toString(), "INVALID_HOLD_STATE", "released");

        InOrder order = inOrder(ledger, canceller);
        order.verify(ledger).markFailed(ORG, LEDGER_STEP_ID, "INVALID_HOLD_STATE: released", answer, null);
        order.verify(canceller).cancel(auction);
        assertThat(count(AuctionSettlementStepType.LEDGER_CONFIRM, AnswerOutcome.CANCELLED)).isEqualTo(1);
        assertThat(count(AuctionSettlementStepType.LEDGER_CONFIRM, AnswerOutcome.FAILED)).isZero();
    }

    @Test
    @DisplayName("applyConfirmRejected: a transient rejection of a flagged auction cancels it, with no retry (#14266)")
    void applyConfirmRejected_shouldCancelWithoutRetry_whenCancelPendingAndTransient() {
        UUID answer = UUID.randomUUID();
        auction.markCancelPending();
        lenient().when(ledgerStep.hasAttemptsLeft(anyInt())).thenReturn(true);

        handler.applyConfirmRejected(ORG, BID_ID, answer, COMMAND.toString(), "TIMEOUT", null);

        verify(ledger).markFailed(ORG, LEDGER_STEP_ID, "TIMEOUT", answer, null);
        verify(canceller).cancel(auction);
        assertThat(count(AuctionSettlementStepType.LEDGER_CONFIRM, AnswerOutcome.RETRY_SCHEDULED)).isZero();
    }

    @Test
    @DisplayName("applyConfirmRejected: without a pending archive the same rejection still fails the auction")
    void applyConfirmRejected_shouldNotCancel_whenNotCancelPending() {
        handler.applyConfirmRejected(ORG, BID_ID, UUID.randomUUID(), COMMAND.toString(), "INVALID_HOLD_STATE", null);

        assertThat(auction.getStatus()).isEqualTo(AuctionStatus.FAILED_SETTLEMENT);
        verifyNoInteractions(canceller);
    }

    @Test
    @DisplayName("applyHoldEnded: the winner hold released on a flagged auction cancels it (#14266)")
    void applyHoldEnded_shouldCancelTheAuction_whenCancelPending() {
        UUID answer = UUID.randomUUID();
        auction.markCancelPending();

        handler.applyHoldEnded(ORG, BID_ID, "hld-1", answer, "HOLD_RELEASED");

        verify(ledger).markFailed(ORG, LEDGER_STEP_ID, "HOLD_RELEASED", answer, null);
        verify(canceller).cancel(auction);
    }

    @Test
    @DisplayName("applyHoldEnded: an answer after the flagged auction was cancelled changes nothing (#14266)")
    void applyHoldEnded_shouldIgnore_whenTheFlaggedAuctionIsAlreadyCancelled() {
        auction.markCancelPending();
        auction.transitionTo(AuctionStatus.CANCELLED);

        handler.applyHoldEnded(ORG, BID_ID, "hld-1", UUID.randomUUID(), "HOLD_RELEASED");

        verifyNoInteractions(canceller);
        verify(ledger, never()).markFailed(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("applyHoldConfirmed: a charge that wins on a flagged auction settles as usual (#14266)")
    void applyHoldConfirmed_shouldSettle_whenCancelPending() {
        auction.markCancelPending();
        when(itemDelivery.dispatch(auction, bid)).thenReturn(Optional.of(UUID.randomUUID()));

        handler.applyHoldConfirmed(ORG, BID_ID, "hld-1", UUID.randomUUID(), COMMAND.toString());

        assertThat(auction.getStatus()).isEqualTo(AuctionStatus.CREDITING_ITEM);
        verifyNoInteractions(canceller);
    }

    @Test
    @DisplayName("applyConfirmRejected: a rejection without a reason records the default error")
    void applyConfirmRejected_shouldRecordTheDefaultError_whenThereIsNoReason() {
        UUID command = UUID.randomUUID();
        when(ledgerStep.getCommandEventId()).thenReturn(command);

        handler.applyConfirmRejected(ORG, BID_ID, UUID.randomUUID(), command.toString(), null, null);

        verify(ledger).markFailed(eq(ORG), eq(LEDGER_STEP_ID), eq(AuctionWinnerSettlementAnswerHandler.DEFAULT_REJECTION),
                any(UUID.class), isNull());
    }

    @Test
    @DisplayName("applyConfirmRejected: a rejection of another command is ignored")
    void applyConfirmRejected_shouldIgnore_whenItAnswersAnotherCommand() {
        when(ledgerStep.getCommandEventId()).thenReturn(UUID.randomUUID());

        handler.applyConfirmRejected(ORG, BID_ID, UUID.randomUUID(), UUID.randomUUID().toString(), "X", "y");

        verifyNoInteractions(ledger);
        assertThat(auction.getStatus()).isEqualTo(AuctionStatus.CONFIRMING_LEDGER);
        assertThat(count(AuctionSettlementStepType.LEDGER_CONFIRM, AnswerOutcome.IGNORED)).isEqualTo(1);
    }

    @Test
    @DisplayName("applyHoldEnded: a hold that ends before the auction is charging is ignored")
    void applyHoldEnded_shouldIgnore_whenNoChargeWasRequested() {
        when(ledgerStep.getAttempts()).thenReturn(0);
        when(ledgerStep.getCommandEventId()).thenReturn(null);
        auction.setStatus(AuctionStatus.EVALUATING_WINNER);

        handler.applyHoldEnded(ORG, BID_ID, "hld-1", UUID.randomUUID(), "HOLD_EXPIRED");

        verifyNoInteractions(ledger);
        assertThat(auction.getStatus()).isEqualTo(AuctionStatus.EVALUATING_WINNER);
    }

    @Test
    @DisplayName("applyHoldEnded: evidence about another hold never fails the settlement")
    void applyHoldEnded_shouldIgnore_whenTheHoldIsNotTheBids() {
        handler.applyHoldEnded(ORG, BID_ID, "hld-other", UUID.randomUUID(), "HOLD_EXPIRED");

        verifyNoInteractions(ledger);
        assertThat(auction.getStatus()).isEqualTo(AuctionStatus.CONFIRMING_LEDGER);
        assertThat(count(AuctionSettlementStepType.LEDGER_CONFIRM, AnswerOutcome.IGNORED)).isEqualTo(1);
    }

    @Test
    @DisplayName("applyHoldEnded: a hold that ends after the settlement already failed changes nothing")
    void applyHoldEnded_shouldIgnore_whenTheAuctionAlreadyFailed() {
        auction.setStatus(AuctionStatus.FAILED_SETTLEMENT);

        handler.applyHoldEnded(ORG, BID_ID, "hld-1", UUID.randomUUID(), "HOLD_EXPIRED");

        verifyNoInteractions(ledger);
        assertThat(count(AuctionSettlementStepType.LEDGER_CONFIRM, AnswerOutcome.IGNORED)).isEqualTo(1);
    }

    @Test
    @DisplayName("applyItemCredited: confirms the delivery and moves to RELEASING_LOSERS")
    void applyItemCredited_shouldConfirmAndRelease() {
        auction.setStatus(AuctionStatus.CREDITING_ITEM);
        UUID answer = UUID.randomUUID();

        handler.applyItemCredited(ORG, AUCTION_ID, BID_ID, answer);

        verify(ledger).markConfirmed(ORG, ITEM_STEP_ID, answer);
        assertThat(auction.getStatus()).isEqualTo(AuctionStatus.RELEASING_LOSERS);
        assertThat(count(AuctionSettlementStepType.ITEM_CREDIT, AnswerOutcome.CONFIRMED)).isEqualTo(1);
    }

    @Test
    @DisplayName("applyItemCredited: an answer naming another auction than the bid's is ignored")
    void applyItemCredited_shouldIgnore_whenTheAuctionIsNotTheBids() {
        auction.setStatus(AuctionStatus.CREDITING_ITEM);

        handler.applyItemCredited(ORG, UUID.randomUUID(), BID_ID, UUID.randomUUID());

        verifyNoInteractions(ledger);
        assertThat(auction.getStatus()).isEqualTo(AuctionStatus.CREDITING_ITEM);
    }

    @Test
    @DisplayName("applyItemCredited: a credit recorded after the settlement failed leaves the auction as it is")
    void applyItemCredited_shouldRecordWithoutMoving_whenTheAuctionAlreadyFailed() {
        auction.setStatus(AuctionStatus.FAILED_SETTLEMENT);

        handler.applyItemCredited(ORG, AUCTION_ID, BID_ID, UUID.randomUUID());

        assertThat(auction.getStatus()).isEqualTo(AuctionStatus.FAILED_SETTLEMENT);
        assertThat(count(AuctionSettlementStepType.ITEM_CREDIT, AnswerOutcome.CONFIRMED_OUT_OF_STATE))
                .isEqualTo(1);
    }

    @Test
    @DisplayName("applyItemCreditFailed: fails the delivery and the auction, with the reason")
    void applyItemCreditFailed_shouldFailTheSettlement() {
        auction.setStatus(AuctionStatus.CREDITING_ITEM);
        UUID answer = UUID.randomUUID();

        handler.applyItemCreditFailed(ORG, AUCTION_ID, BID_ID, answer, "INVENTORY_CAPACITY_EXCEEDED");

        verify(ledger).markFailed(ORG, ITEM_STEP_ID, "INVENTORY_CAPACITY_EXCEEDED", answer, null);
        assertThat(auction.getStatus()).isEqualTo(AuctionStatus.FAILED_SETTLEMENT);
    }

    @Test
    @DisplayName("applyItemCreditFailed: TECHNICAL_FAILURE with attempts left keeps the auction and schedules a "
            + "new ITEM_CONFIRMED (tpi-market#427)")
    void applyItemCreditFailed_shouldScheduleRetry_onTechnicalFailure() {
        auction.setStatus(AuctionStatus.CREDITING_ITEM);
        when(itemStep.hasAttemptsLeft(3)).thenReturn(true);
        UUID answer = UUID.randomUUID();

        handler.applyItemCreditFailed(ORG, AUCTION_ID, BID_ID, answer, "TECHNICAL_FAILURE");

        verify(ledger).markFailed(eq(ORG), eq(ITEM_STEP_ID), eq("TECHNICAL_FAILURE"), eq(answer),
                org.mockito.ArgumentMatchers.notNull());
        assertThat(auction.getStatus()).isEqualTo(AuctionStatus.CREDITING_ITEM);
        assertThat(count(AuctionSettlementStepType.ITEM_CREDIT, AnswerOutcome.RETRY_SCHEDULED)).isEqualTo(1);
    }

    @Test
    @DisplayName("applyItemCreditFailed: TECHNICAL_FAILURE with the attempts spent fails the settlement "
            + "(tpi-market#427)")
    void applyItemCreditFailed_shouldFailTheSettlement_whenTechnicalFailureExhaustsAttempts() {
        auction.setStatus(AuctionStatus.CREDITING_ITEM);
        when(itemStep.hasAttemptsLeft(3)).thenReturn(false);
        UUID answer = UUID.randomUUID();

        handler.applyItemCreditFailed(ORG, AUCTION_ID, BID_ID, answer, "TECHNICAL_FAILURE");

        verify(ledger).markFailed(ORG, ITEM_STEP_ID, "TECHNICAL_FAILURE", answer, null);
        assertThat(auction.getStatus()).isEqualTo(AuctionStatus.FAILED_SETTLEMENT);
    }

    @Test
    @DisplayName("applyItemCreditFailed: a flagged auction whose charge won fails the settlement, not cancels it (#14266)")
    void applyItemCreditFailed_shouldFailTheSettlement_whenCancelPendingAndChargeWon() {
        auction.markCancelPending();
        auction.setStatus(AuctionStatus.CREDITING_ITEM);
        UUID answer = UUID.randomUUID();

        handler.applyItemCreditFailed(ORG, AUCTION_ID, BID_ID, answer, "INVENTORY_CAPACITY_EXCEEDED");

        verify(ledger).markFailed(ORG, ITEM_STEP_ID, "INVENTORY_CAPACITY_EXCEEDED", answer, null);
        assertThat(auction.getStatus()).isEqualTo(AuctionStatus.FAILED_SETTLEMENT);
        verifyNoInteractions(canceller);
    }

    @Test
    @DisplayName("applyItemCreditFailed: a failure after the delivery was confirmed is a duplicate")
    void applyItemCreditFailed_shouldChangeNothing_whenAlreadyCredited() {
        auction.setStatus(AuctionStatus.RELEASING_LOSERS);
        when(itemStep.isResolved()).thenReturn(true);

        handler.applyItemCreditFailed(ORG, AUCTION_ID, BID_ID, UUID.randomUUID(), "LATE");

        verifyNoInteractions(ledger);
        assertThat(auction.getStatus()).isEqualTo(AuctionStatus.RELEASING_LOSERS);
        assertThat(count(AuctionSettlementStepType.ITEM_CREDIT, AnswerOutcome.DUPLICATE)).isEqualTo(1);
    }
}
