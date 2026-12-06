package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionResultDto;
import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionResultStepDto;
import ar.edu.utn.frc.tup.p4.entities.AuctionBidEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionSettlementStepEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionWinnerResolutionEntity;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionResultOutcome;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionResultState;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionResultStepStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepType;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionSettlementStepRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionWinnerResolutionRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Visibility rules of the auction result per state and per viewer (US-8397 / Task-11468, decision D4). */
@ExtendWith(MockitoExtension.class)
@DisplayName("AuctionResultReader")
class AuctionResultReaderTest {

    private static final UUID ORG = TestOrganizations.ORG_A;
    private static final UUID AUCTION_ID = UUID.fromString("b79e6bd3-4217-4a6c-bae9-739ce8db1831");
    private static final LocalDateTime NOW = LocalDateTime.parse("2026-10-23T12:00:00");
    private static final long WINNER_BID = 11L;
    private static final long LOSER_BID = 12L;
    private static final long OTHER_LOSER_BID = 13L;

    @Mock private AuctionWinnerResolutionRepository resolutions;
    @Mock private AuctionSettlementStepRepository steps;
    @Mock private AuctionBidRepository bids;

    private AuctionResultReader reader;

    @BeforeEach
    void setUp() {
        reader = new AuctionResultReader(resolutions, steps, bids);
    }

    @ParameterizedTest
    @CsvSource({
            "OPEN,OPEN", "MARKED_DESERTED,DESERTED", "CANCELLED,CANCELLED",
            "EVALUATING_WINNER,CLOSING", "CONFIRMING_LEDGER,CLOSING", "CREDITING_ITEM,CLOSING",
            "RELEASING_LOSERS,CLOSING", "FAILED_SETTLEMENT,SETTLEMENT_FAILED", "CLOSED,COMPLETE"})
    @DisplayName("every state after opening maps to a stable public state")
    void state_should_mapToThePublicEnum(AuctionStatus status, AuctionResultState expected) {
        lenient().when(resolutions.findByOrganizationIdAndAuctionId(ORG, AUCTION_ID)).thenReturn(Optional.empty());

        AuctionResultDto result = reader.read(auction(status), true, "student-9");

        assertThat(result.getState()).isEqualTo(expected);
        assertThat(result.getOutcome()).isNull();
        assertThat(result.getFinalAmount()).isNull();
        assertThat(result.getSteps()).isNull();
    }

    @ParameterizedTest
    @EnumSource(value = AuctionStatus.class, names = {"DRAFT", "SCHEDULED"})
    @DisplayName("an auction in preparation has no result")
    void preparation_should_haveNoResult(AuctionStatus status) {
        assertThat(reader.read(auction(status), false, "prof-1")).isNull();
        verifyNoInteractions(resolutions, steps, bids);
    }

    @ParameterizedTest
    @EnumSource(value = AuctionStatus.class, names = {"OPEN", "MARKED_DESERTED", "CANCELLED"})
    @DisplayName("states that never pick a winner do not read settlement data")
    void noWinnerStates_should_notReadSettlement(AuctionStatus status) {
        reader.read(auction(status), false, "prof-1");

        verifyNoInteractions(resolutions, steps, bids);
    }

    @Nested
    @DisplayName("with a resolved winner")
    class Resolved {

        @BeforeEach
        void resolve() {
            when(resolutions.findByOrganizationIdAndAuctionId(ORG, AUCTION_ID)).thenReturn(Optional.of(
                    AuctionWinnerResolutionEntity.direct(ORG, AUCTION_ID, WINNER_BID, new BigDecimal("50.00"),
                            NOW)));
        }

        @Test
        @DisplayName("the winner sees WON, the own final amount, and the charge and delivery status")
        void winner_should_seeOwnOutcome() {
            when(bids.findLatestBid(ORG, AUCTION_ID, "winner")).thenReturn(Optional.of(bid(WINNER_BID, "winner")));
            when(steps.findByOrganizationIdAndAuctionIdOrderByIdAsc(ORG, AUCTION_ID)).thenReturn(List.of(
                    step(AuctionSettlementStepType.LEDGER_CONFIRM, WINNER_BID, "CONFIRMED"),
                    step(AuctionSettlementStepType.ITEM_CREDIT, WINNER_BID, "IN_FLIGHT"),
                    step(AuctionSettlementStepType.LOSER_RELEASE, LOSER_BID, "PENDING")));

            AuctionResultDto result = reader.read(auction(AuctionStatus.CREDITING_ITEM), true, "winner");

            assertThat(result.getState()).isEqualTo(AuctionResultState.CLOSING);
            assertThat(result.getOutcome()).isEqualTo(AuctionResultOutcome.WON);
            assertThat(result.getFinalAmount()).isEqualByComparingTo("50.00");
            assertThat(result.getChargeStatus()).isEqualTo(AuctionResultStepStatus.CONFIRMED);
            assertThat(result.getDeliveryStatus()).isEqualTo(AuctionResultStepStatus.IN_PROGRESS);
            assertThat(result.getReleaseStatus()).isNull();
            assertThat(result.getWinnerBidId()).isNull();
            assertThat(result.getSteps()).isNull();
        }

        @Test
        @DisplayName("a winner whose settlement is not registered yet sees PENDING steps")
        void winner_should_seePending_whenNoStepsYet() {
            when(bids.findLatestBid(ORG, AUCTION_ID, "winner")).thenReturn(Optional.of(bid(WINNER_BID, "winner")));
            when(steps.findByOrganizationIdAndAuctionIdOrderByIdAsc(ORG, AUCTION_ID)).thenReturn(List.of());

            AuctionResultDto result = reader.read(auction(AuctionStatus.EVALUATING_WINNER), true, "winner");

            assertThat(result.getChargeStatus()).isEqualTo(AuctionResultStepStatus.PENDING);
            assertThat(result.getDeliveryStatus()).isEqualTo(AuctionResultStepStatus.PENDING);
        }

        @Test
        @DisplayName("a failed charge is reported to the winner as FAILED")
        void winner_should_seeAFailedCharge() {
            when(bids.findLatestBid(ORG, AUCTION_ID, "winner")).thenReturn(Optional.of(bid(WINNER_BID, "winner")));
            when(steps.findByOrganizationIdAndAuctionIdOrderByIdAsc(ORG, AUCTION_ID)).thenReturn(List.of(
                    step(AuctionSettlementStepType.LEDGER_CONFIRM, WINNER_BID, "FAILED"),
                    step(AuctionSettlementStepType.ITEM_CREDIT, WINNER_BID, "PENDING")));

            AuctionResultDto result = reader.read(auction(AuctionStatus.FAILED_SETTLEMENT), true, "winner");

            assertThat(result.getState()).isEqualTo(AuctionResultState.SETTLEMENT_FAILED);
            assertThat(result.getChargeStatus()).isEqualTo(AuctionResultStepStatus.FAILED);
        }

        @Test
        @DisplayName("a loser sees LOST and only the release status of the own bid")
        void loser_should_seeOwnRelease() {
            when(bids.findLatestBid(ORG, AUCTION_ID, "loser")).thenReturn(Optional.of(bid(LOSER_BID, "loser")));
            when(steps.findByOrganizationIdAndAuctionIdOrderByIdAsc(ORG, AUCTION_ID)).thenReturn(List.of(
                    step(AuctionSettlementStepType.LEDGER_CONFIRM, WINNER_BID, "CONFIRMED"),
                    step(AuctionSettlementStepType.LOSER_RELEASE, LOSER_BID, "CONFIRMED"),
                    step(AuctionSettlementStepType.LOSER_RELEASE, OTHER_LOSER_BID, "PENDING")));

            AuctionResultDto result = reader.read(auction(AuctionStatus.RELEASING_LOSERS), true, "loser");

            assertThat(result.getOutcome()).isEqualTo(AuctionResultOutcome.LOST);
            assertThat(result.getReleaseStatus()).isEqualTo(AuctionResultStepStatus.CONFIRMED);
            assertThat(result.getFinalAmount()).isNull();
            assertThat(result.getChargeStatus()).isNull();
            assertThat(result.getDeliveryStatus()).isNull();
            assertThat(result.getSteps()).isNull();
        }

        @Test
        @DisplayName("a loser whose release is not registered yet sees PENDING")
        void loser_should_seePending_whenNoStepsYet() {
            when(bids.findLatestBid(ORG, AUCTION_ID, "loser")).thenReturn(Optional.of(bid(LOSER_BID, "loser")));
            when(steps.findByOrganizationIdAndAuctionIdOrderByIdAsc(ORG, AUCTION_ID)).thenReturn(List.of());

            AuctionResultDto result = reader.read(auction(AuctionStatus.EVALUATING_WINNER), true, "loser");

            assertThat(result.getOutcome()).isEqualTo(AuctionResultOutcome.LOST);
            assertThat(result.getReleaseStatus()).isEqualTo(AuctionResultStepStatus.PENDING);
        }

        @Test
        @DisplayName("losing bids pay: a charged loser sees LOST and the own charge status, no release status")
        void chargedLoser_should_seeOwnCharge() {
            AuctionBidEntity charged = bid(LOSER_BID, "loser");
            ReflectionTestUtils.setField(charged, "status", AuctionBidStatus.CHARGED);
            when(bids.findLatestBid(ORG, AUCTION_ID, "loser"))
                    .thenReturn(Optional.of(charged));
            when(steps.findByOrganizationIdAndAuctionIdOrderByIdAsc(ORG, AUCTION_ID)).thenReturn(List.of(
                    step(AuctionSettlementStepType.LEDGER_CONFIRM, WINNER_BID, "CONFIRMED"),
                    step(AuctionSettlementStepType.LOSER_CHARGE, LOSER_BID, "CONFIRMED"),
                    step(AuctionSettlementStepType.LOSER_CHARGE, OTHER_LOSER_BID, "FAILED")));

            AuctionResultDto result = reader.read(chargingAuction(AuctionStatus.CLOSED), true, "loser");

            assertThat(result.getOutcome()).isEqualTo(AuctionResultOutcome.LOST);
            assertThat(result.getChargeStatus()).isEqualTo(AuctionResultStepStatus.CONFIRMED);
            assertThat(result.getReleaseStatus()).isNull();
            assertThat(result.getFinalAmount()).isNull();
            assertThat(result.getDeliveryStatus()).isNull();
            assertThat(result.getSteps()).isNull();
        }

        @Test
        @DisplayName("losing bids pay: a loser whose charge failed on an expired hold sees it FAILED")
        void releasedLoser_should_seeAFailedCharge() {
            AuctionBidEntity released = bid(LOSER_BID, "loser");
            ReflectionTestUtils.setField(released, "status", AuctionBidStatus.RELEASED);
            when(bids.findLatestBid(ORG, AUCTION_ID, "loser"))
                    .thenReturn(Optional.of(released));
            when(steps.findByOrganizationIdAndAuctionIdOrderByIdAsc(ORG, AUCTION_ID)).thenReturn(List.of(
                    step(AuctionSettlementStepType.LOSER_CHARGE, LOSER_BID, "FAILED")));

            AuctionResultDto result = reader.read(chargingAuction(AuctionStatus.CLOSED), true, "loser");

            assertThat(result.getOutcome()).isEqualTo(AuctionResultOutcome.LOST);
            assertThat(result.getChargeStatus()).isEqualTo(AuctionResultStepStatus.FAILED);
            assertThat(result.getReleaseStatus()).isNull();
        }

        @Test
        @DisplayName("losing bids pay: during an admin cancellation the loser sees the release, not the failed charge")
        void cancellingLoser_should_seeTheRelease() {
            when(bids.findLatestBid(ORG, AUCTION_ID, "loser"))
                    .thenReturn(Optional.of(bid(LOSER_BID, "loser")));
            when(steps.findByOrganizationIdAndAuctionIdOrderByIdAsc(ORG, AUCTION_ID)).thenReturn(List.of(
                    step(AuctionSettlementStepType.LOSER_CHARGE, LOSER_BID, "FAILED"),
                    step(AuctionSettlementStepType.LOSER_RELEASE, LOSER_BID, "PENDING")));

            AuctionResultDto result = reader.read(chargingAuction(AuctionStatus.RELEASING_LOSERS), true, "loser");

            assertThat(result.getOutcome()).isEqualTo(AuctionResultOutcome.LOST);
            assertThat(result.getReleaseStatus()).isEqualTo(AuctionResultStepStatus.PENDING);
            assertThat(result.getChargeStatus()).isNull();
        }

        @Test
        @DisplayName("losing bids pay: a loser whose charge is not registered yet sees it PENDING")
        void loser_should_seeAPendingCharge_whenNoStepsYet() {
            when(bids.findLatestBid(ORG, AUCTION_ID, "loser"))
                    .thenReturn(Optional.of(bid(LOSER_BID, "loser")));
            when(steps.findByOrganizationIdAndAuctionIdOrderByIdAsc(ORG, AUCTION_ID)).thenReturn(List.of());

            AuctionResultDto result = reader.read(chargingAuction(AuctionStatus.EVALUATING_WINNER), true, "loser");

            assertThat(result.getOutcome()).isEqualTo(AuctionResultOutcome.LOST);
            assertThat(result.getChargeStatus()).isEqualTo(AuctionResultStepStatus.PENDING);
            assertThat(result.getReleaseStatus()).isNull();
        }

        @Test
        @DisplayName("losing bids pay: staff sees every loser charge among the steps")
        void staff_should_seeTheLoserCharges() {
            when(bids.findById(WINNER_BID)).thenReturn(Optional.of(bid(WINNER_BID, "winner")));
            when(steps.findByOrganizationIdAndAuctionIdOrderByIdAsc(ORG, AUCTION_ID)).thenReturn(List.of(
                    step(AuctionSettlementStepType.LEDGER_CONFIRM, WINNER_BID, "CONFIRMED"),
                    step(AuctionSettlementStepType.ITEM_CREDIT, WINNER_BID, "CONFIRMED"),
                    step(AuctionSettlementStepType.LOSER_CHARGE, LOSER_BID, "CONFIRMED"),
                    step(AuctionSettlementStepType.LOSER_CHARGE, OTHER_LOSER_BID, "FAILED")));

            AuctionResultDto result = reader.read(chargingAuction(AuctionStatus.CLOSED), false, "prof-1");

            assertThat(result.getSteps()).extracting(AuctionResultStepDto::getStepType,
                            AuctionResultStepDto::getStatus)
                    .contains(tuple(AuctionSettlementStepType.LOSER_CHARGE, AuctionResultStepStatus.CONFIRMED),
                            tuple(AuctionSettlementStepType.LOSER_CHARGE, AuctionResultStepStatus.FAILED));
        }

        @Test
        @DisplayName("a student whose bid never held coins sees the state only")
        void rejectedBidder_should_seeTheStateOnly() {
            AuctionBidEntity rejected = bid(OTHER_LOSER_BID, "rejected");
            ReflectionTestUtils.setField(rejected, "status", AuctionBidStatus.REJECTED);
            when(bids.findLatestBid(ORG, AUCTION_ID, "rejected")).thenReturn(Optional.of(rejected));
            when(steps.findByOrganizationIdAndAuctionIdOrderByIdAsc(ORG, AUCTION_ID)).thenReturn(List.of());

            AuctionResultDto result = reader.read(auction(AuctionStatus.CLOSED), true, "rejected");

            assertThat(result.getOutcome()).isNull();
            assertThat(result.getReleaseStatus()).isNull();
        }

        @Test
        @DisplayName("a student without a bid sees the state only")
        void otherStudent_should_seeTheStateOnly() {
            when(bids.findLatestBid(ORG, AUCTION_ID, "other")).thenReturn(Optional.empty());

            AuctionResultDto result = reader.read(auction(AuctionStatus.CLOSED), true, "other");

            assertThat(result.getState()).isEqualTo(AuctionResultState.COMPLETE);
            assertThat(result.getOutcome()).isNull();
            assertThat(result.getFinalAmount()).isNull();
            assertThat(result.getChargeStatus()).isNull();
            assertThat(result.getReleaseStatus()).isNull();
            assertThat(result.getWinnerBidId()).isNull();
            assertThat(result.getWinnerStudentId()).isNull();
            assertThat(result.getSteps()).isNull();
        }

        @Test
        @DisplayName("staff sees the winner, the final amount and the status of every step")
        void staff_should_seeTheWinnerAndEveryStep() {
            when(bids.findById(WINNER_BID)).thenReturn(Optional.of(bid(WINNER_BID, "winner")));
            when(steps.findByOrganizationIdAndAuctionIdOrderByIdAsc(ORG, AUCTION_ID)).thenReturn(List.of(
                    step(AuctionSettlementStepType.LEDGER_CONFIRM, WINNER_BID, "CONFIRMED"),
                    step(AuctionSettlementStepType.ITEM_CREDIT, WINNER_BID, "CONFIRMED"),
                    step(AuctionSettlementStepType.LOSER_RELEASE, LOSER_BID, "IN_FLIGHT")));

            AuctionResultDto result = reader.read(auction(AuctionStatus.RELEASING_LOSERS), false, "prof-1");

            assertThat(result.getWinnerBidId()).isEqualTo(WINNER_BID);
            assertThat(result.getWinnerStudentId()).isEqualTo("winner");
            assertThat(result.getFinalAmount()).isEqualByComparingTo("50.00");
            assertThat(result.getOutcome()).isNull();
            assertThat(result.getSteps()).extracting(AuctionResultStepDto::getStepType,
                            AuctionResultStepDto::getStatus)
                    .containsExactly(
                            tuple(AuctionSettlementStepType.LEDGER_CONFIRM,
                                    AuctionResultStepStatus.CONFIRMED),
                            tuple(AuctionSettlementStepType.ITEM_CREDIT,
                                    AuctionResultStepStatus.CONFIRMED),
                            tuple(AuctionSettlementStepType.LOSER_RELEASE,
                                    AuctionResultStepStatus.IN_PROGRESS));
        }
    }

    @Test
    @DisplayName("staff of an auction not resolved yet sees the state only")
    void staff_should_seeTheStateOnly_beforeTheResolution() {
        when(resolutions.findByOrganizationIdAndAuctionId(ORG, AUCTION_ID)).thenReturn(Optional.empty());

        AuctionResultDto result = reader.read(auction(AuctionStatus.EVALUATING_WINNER), false, "prof-1");

        assertThat(result.getState()).isEqualTo(AuctionResultState.CLOSING);
        assertThat(result.getWinnerBidId()).isNull();
        assertThat(result.getSteps()).isNull();
    }

    private static AuctionEntity auction(AuctionStatus status) {
        AuctionEntity auction = new AuctionEntity();
        ReflectionTestUtils.setField(auction, "id", AUCTION_ID);
        auction.setOrganizationId(ORG);
        auction.setStatus(status);
        return auction;
    }

    private static AuctionEntity chargingAuction(AuctionStatus status) {
        AuctionEntity auction = auction(status);
        auction.setLosingBidsPay(true);
        return auction;
    }

    private static AuctionBidEntity bid(long id, String studentId) {
        AuctionBidEntity bid = AuctionBidEntity.place(auction(AuctionStatus.CLOSED), studentId, BigDecimal.TEN);
        ReflectionTestUtils.setField(bid, "id", id);
        ReflectionTestUtils.setField(bid, "status",
                id == WINNER_BID ? AuctionBidStatus.WINNING : AuctionBidStatus.OUTBID);
        return bid;
    }

    private static AuctionSettlementStepEntity step(AuctionSettlementStepType type, long bidId, String status) {
        AuctionSettlementStepEntity step = AuctionSettlementStepEntity.pending(ORG, AUCTION_ID, type, bidId,
                "hold-" + bidId, NOW);
        ReflectionTestUtils.setField(step, "status",
                AuctionSettlementStepStatus.valueOf(status));
        return step;
    }
}
