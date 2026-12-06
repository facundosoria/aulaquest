package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.AuctionBidEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.entities.AuctionSettlementStepEntity;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionCancelCause;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionMode;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepType;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.BankHoldReleaseReason;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionSettlementStepRepository;
import ar.edu.utn.frc.tup.p4.services.AiCreditOrderService;
import ar.edu.utn.frc.tup.p4.services.AuctionBidReleaser;
import ar.edu.utn.frc.tup.p4.services.AuctionNoticePublisher;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * A settling auction of an archived cohort is cancelled, its bids released,
 * its bidders told and, for AI credits, its reservation released (GitHub #357,
 * Task #14266).
 */
@ExtendWith(MockitoExtension.class)
class SettlingAuctionCancellerTest {

    private static final Long WINNER_BID_ID = 41L;
    private static final String WINNER_HOLD_ID = "hold-41";

    @Mock private AuctionRepository auctions;
    @Mock private AuctionBidRepository bids;
    @Mock private AuctionSettlementStepRepository steps;
    @Mock private AuctionBidReleaser releaser;
    @Mock private AuctionNoticePublisher notices;
    @Mock private AiCreditOrderService aiCredits;

    private SettlingAuctionCanceller canceller;

    @BeforeEach
    void setUp() {
        canceller = new SettlingAuctionCanceller(auctions, bids, steps, releaser, notices, aiCredits);
    }

    @ParameterizedTest
    @EnumSource(value = AuctionStatus.class, names = {"EVALUATING_WINNER", "CONFIRMING_LEDGER", "FAILED_SETTLEMENT"})
    void cancel_should_saveThenReleaseEveryBidThenAnnounce(AuctionStatus status) {
        AuctionEntity auction = auction(status, ItemType.SHIELD);
        when(auctions.saveAndFlush(auction)).thenReturn(auction);

        AuctionEntity cancelled = canceller.cancel(auction);

        assertThat(cancelled.getStatus()).isEqualTo(AuctionStatus.CANCELLED);
        InOrder order = inOrder(auctions, releaser, notices);
        order.verify(auctions).saveAndFlush(auction);
        order.verify(releaser).releaseBidHolds(auction, BankHoldReleaseReason.AUCTION_CANCELLED);
        order.verify(notices).cancelled(auction, AuctionCancelCause.COURSE_ARCHIVED);
        verifyNoInteractions(aiCredits);
    }

    @Test
    void cancel_should_useTheSavedAuction() {
        AuctionEntity auction = auction(AuctionStatus.EVALUATING_WINNER, ItemType.SHIELD);
        AuctionEntity saved = auction(AuctionStatus.CANCELLED, ItemType.SHIELD);
        when(auctions.saveAndFlush(auction)).thenReturn(saved);

        assertThat(canceller.cancel(auction)).isSameAs(saved);

        verify(releaser).releaseBidHolds(saved, BankHoldReleaseReason.AUCTION_CANCELLED);
        verify(notices).cancelled(saved, AuctionCancelCause.COURSE_ARCHIVED);
    }

    @Test
    void cancel_should_scheduleTheReservationCancellation_when_aiCredits() {
        AuctionEntity auction = auction(AuctionStatus.EVALUATING_WINNER, ItemType.AI_CREDITS);
        when(auctions.saveAndFlush(auction)).thenReturn(auction);
        AuctionBidEntity winner = mock(AuctionBidEntity.class);
        when(winner.getHoldId()).thenReturn(WINNER_HOLD_ID);
        when(bids.findById(WINNER_BID_ID)).thenReturn(Optional.of(winner));

        canceller.cancel(auction);

        verify(aiCredits).scheduleCancellation(auction.getId(), WINNER_HOLD_ID);
    }

    @Test
    void cancel_should_scheduleWithoutHold_when_aiCreditsWinnerIsGone() {
        AuctionEntity auction = auction(AuctionStatus.EVALUATING_WINNER, ItemType.AI_CREDITS);
        auction.setWinnerBidId(null);
        when(auctions.saveAndFlush(auction)).thenReturn(auction);

        canceller.cancel(auction);

        verify(aiCredits).scheduleCancellation(auction.getId(), null);
        verify(bids, never()).findById(any());
    }

    @Test
    void chargeConfirmed_should_beTrue_only_when_theWinnerLedgerStepIsConfirmed() {
        AuctionEntity auction = auction(AuctionStatus.FAILED_SETTLEMENT, ItemType.SHIELD);
        AuctionSettlementStepEntity confirmed = mock(AuctionSettlementStepEntity.class);
        when(confirmed.getStatus()).thenReturn(AuctionSettlementStepStatus.CONFIRMED);
        when(steps.findByOrganizationIdAndStepTypeAndBidId(TestOrganizations.ORG_A,
                AuctionSettlementStepType.LEDGER_CONFIRM, WINNER_BID_ID)).thenReturn(Optional.of(confirmed));

        assertThat(canceller.chargeConfirmed(auction)).isTrue();
    }

    @ParameterizedTest
    @EnumSource(value = AuctionSettlementStepStatus.class, names = "CONFIRMED", mode = EnumSource.Mode.EXCLUDE)
    void chargeConfirmed_should_beFalse_when_theLedgerStepIsNotConfirmed(AuctionSettlementStepStatus status) {
        AuctionEntity auction = auction(AuctionStatus.FAILED_SETTLEMENT, ItemType.SHIELD);
        AuctionSettlementStepEntity step = mock(AuctionSettlementStepEntity.class);
        when(step.getStatus()).thenReturn(status);
        when(steps.findByOrganizationIdAndStepTypeAndBidId(TestOrganizations.ORG_A,
                AuctionSettlementStepType.LEDGER_CONFIRM, WINNER_BID_ID)).thenReturn(Optional.of(step));

        assertThat(canceller.chargeConfirmed(auction)).isFalse();
    }

    @Test
    void chargeConfirmed_should_beFalse_when_thereIsNoLedgerStepOrWinner() {
        AuctionEntity auction = auction(AuctionStatus.FAILED_SETTLEMENT, ItemType.SHIELD);
        when(steps.findByOrganizationIdAndStepTypeAndBidId(TestOrganizations.ORG_A,
                AuctionSettlementStepType.LEDGER_CONFIRM, WINNER_BID_ID)).thenReturn(Optional.empty());

        assertThat(canceller.chargeConfirmed(auction)).isFalse();

        auction.setWinnerBidId(null);
        assertThat(canceller.chargeConfirmed(auction)).isFalse();
    }

    private static AuctionEntity auction(AuctionStatus status, ItemType itemType) {
        AuctionEntity auction = new AuctionEntity();
        auction.setOrganizationId(TestOrganizations.ORG_A);
        auction.setCourseId("14266000-0000-4000-8000-000000000001");
        auction.setMode(AuctionMode.VISIBLE);
        auction.setStatus(status);
        auction.setWinnerBidId(WINNER_BID_ID);
        auction.setItemSnapshot(AuctionItemSnapshot.builder().templateId("prize").itemType(itemType)
                .itemName("Prize").charges(2).applicableChallenges(ChallengeApplicability.ALL).build());
        return auction;
    }
}
