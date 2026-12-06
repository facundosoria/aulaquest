package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.AuctionBidEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionBidRevisionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.exceptions.AuctionBidAdmissionException;
import ar.edu.utn.frc.tup.p4.exceptions.MarketErrorCode;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionMode;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRevisionRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AuctionBidAdmissionPolicyTest {

    private static final LocalDateTime STARTS_AT = LocalDateTime.of(2026, 10, 21, 12, 0);
    private static final LocalDateTime ENDS_AT = STARTS_AT.plusHours(1);
    private static final LocalDateTime VISIBLE_PHASE = STARTS_AT.plusMinutes(30);
    private static final int FINAL_PHASE_MINUTES = 5;
    private static final LocalDateTime FINAL_PHASE_START = ENDS_AT.minusMinutes(FINAL_PHASE_MINUTES);
    private static final UUID AUCTION_ID = UUID.fromString("b79e6bd3-4217-4a6c-bae9-739ce8db1831");
    private static final long BID_ID = 9L;

    private AuctionBidRevisionRepository revisions;
    private AuctionBidAdmissionPolicy policy;

    @BeforeEach
    void setUp() {
        revisions = mock(AuctionBidRevisionRepository.class);
        policy = new AuctionBidAdmissionPolicy(revisions);
    }

    @Test
    void admit_should_reject_when_statusIsNotOpen() {
        AuctionEntity auction = visibleAuction();
        auction.setStatus(AuctionStatus.CANCELLED);

        assertRejected(auction, VISIBLE_PHASE, "100.00", null, null,
                MarketErrorCode.MARKET_AUCTION_BID_NOT_OPEN);
    }

    @Test
    void admit_should_reject_when_closedManuallyBeforeItsScheduledEnd() {
        AuctionEntity auction = visibleAuction();
        auction.closeEarlyForWinnerEvaluation(VISIBLE_PHASE);

        assertThat(auction.getEndsAt()).isEqualTo(ENDS_AT).isAfter(VISIBLE_PHASE);
        assertRejected(auction, VISIBLE_PHASE, "100.00", null, null,
                MarketErrorCode.MARKET_AUCTION_BID_NOT_OPEN);
    }

    @Test
    void admit_should_accept_when_nowEqualsStart() {
        assertThatCode(() -> policy.admit(visibleAuction(), STARTS_AT, amount("100.00"), null, null))
                .doesNotThrowAnyException();
    }

    @Test
    void admit_should_reject_when_nowPrecedesStart() {
        assertRejected(visibleAuction(), STARTS_AT.minusNanos(1), "100.00", null, null,
                MarketErrorCode.MARKET_AUCTION_BID_NOT_STARTED);
    }

    @Test
    void admit_should_rejectWithCodedError_when_startIsMissing() {
        AuctionEntity auction = visibleAuction();
        auction.setStartsAt(null);

        assertRejected(auction, VISIBLE_PHASE, "100.00", null, null,
                MarketErrorCode.MARKET_AUCTION_BID_NOT_STARTED);
    }

    @Test
    void admit_should_reject_when_nowEqualsEnd_evenIfStatusIsOpen() {
        assertRejected(visibleAuction(), ENDS_AT, "100.00", null, null,
                MarketErrorCode.MARKET_AUCTION_BID_ENDED);
    }

    @Test
    void admit_should_rejectWithCodedError_when_endIsMissing() {
        AuctionEntity auction = visibleAuction();
        auction.setEndsAt(null);

        assertRejected(auction, VISIBLE_PHASE, "100.00", null, null,
                MarketErrorCode.MARKET_AUCTION_BID_ENDED);
    }

    @Test
    void admit_should_rejectZero_when_baseIsZero() {
        AuctionEntity auction = visibleAuction();
        auction.setBaseAmount(BigDecimal.ZERO);

        assertRejected(auction, VISIBLE_PHASE, "0", null, null,
                MarketErrorCode.MARKET_AUCTION_BID_AMOUNT_NOT_POSITIVE);
    }

    @Test
    void admit_should_reject_when_amountIsMissing() {
        assertThatThrownBy(() -> policy.admit(visibleAuction(), VISIBLE_PHASE, null, null, null))
                .isInstanceOfSatisfying(AuctionBidAdmissionException.class,
                        failure -> assertThat(failure.getCode())
                                .isEqualTo(MarketErrorCode.MARKET_AUCTION_BID_AMOUNT_REQUIRED));
    }

    @Test
    void admit_should_reject_amountWithScaleGreaterThanTwo() {
        assertRejected(visibleAuction(), VISIBLE_PHASE, "100.001", null, null,
                MarketErrorCode.MARKET_AUCTION_BID_AMOUNT_SCALE_INVALID);
    }

    @Test
    void admit_should_reject_amountThatDoesNotFitNumericNineteenTwo() {
        assertRejected(visibleAuction(), VISIBLE_PHASE, "100000000000000000.00", null, null,
                MarketErrorCode.MARKET_AUCTION_BID_AMOUNT_PRECISION_INVALID);
    }

    @Test
    void admit_should_useSealedPhase_atExactFinalPhaseBoundary() {
        firstConfirmedAt(FINAL_PHASE_START.minusMinutes(1));
        frozenBest("200.00");

        AuctionBidAdmission admission = policy.admit(visibleAuction(), FINAL_PHASE_START, amount("210.00"),
                bid("120.00", AuctionBidStatus.ACTIVE), amount("200.00"));

        assertThat(admission.sealedPhase()).isTrue();
    }

    @Test
    void admit_should_useBlindRules_when_finalPhaseMinutesIsMissing() {
        AuctionEntity auction = visibleAuction();
        auction.setFinalPhaseMinutes(null);

        AuctionBidAdmission admission = policy.admit(auction, VISIBLE_PHASE, amount("100.00"), null, null);

        assertThat(admission.sealedPhase()).isTrue();
    }

    @Test
    void admit_should_acceptVisibleFirstBid_atBase() {
        assertThat(policy.admit(visibleAuction(), VISIBLE_PHASE, amount("100.00"), null, null).sealedPhase())
                .isFalse();
    }

    @Test
    void admit_should_rejectVisibleFirstBid_belowBase() {
        assertRejected(visibleAuction(), VISIBLE_PHASE, "99.99", null, null,
                MarketErrorCode.MARKET_AUCTION_BID_BELOW_BASE);
    }

    @Test
    void admit_should_acceptVisibleImprovement_atBestPlusIncrement() {
        assertThatCode(() -> policy.admit(visibleAuction(), VISIBLE_PHASE, amount("210.00"), bid("180.00"),
                amount("200.00"))).doesNotThrowAnyException();
    }

    @Test
    void admit_should_rejectVisibleImprovement_oneCentBelowBestPlusIncrement() {
        assertRejected(visibleAuction(), VISIBLE_PHASE, "209.99", "180.00", "200.00",
                MarketErrorCode.MARKET_AUCTION_BID_INCREMENT_NOT_MET);
    }

    @Test
    void admit_should_rejectVisibleImprovement_thatDoesNotExceedOwnConfirmedAmount() {
        assertRejected(visibleAuction(), VISIBLE_PHASE, "210.00", "220.00", "200.00",
                MarketErrorCode.MARKET_AUCTION_BID_NOT_ABOVE_OWN);
    }

    @Test
    void admit_should_acceptVisibleImprovement_aboveBest_whenIncrementIsMissing() {
        AuctionEntity auction = visibleAuction();
        auction.setMinIncrement(null);

        assertThatCode(() -> policy.admit(auction, VISIBLE_PHASE, amount("200.01"), bid("180.00"),
                amount("200.00"))).doesNotThrowAnyException();
    }

    @Test
    void admit_should_rejectVisibleImprovement_equalToBest_whenIncrementIsMissing() {
        AuctionEntity auction = visibleAuction();
        auction.setMinIncrement(null);

        assertRejected(auction, VISIBLE_PHASE, "200.00", "180.00", "200.00",
                MarketErrorCode.MARKET_AUCTION_BID_NOT_ABOVE_BEST);
    }

    @Test
    void admit_should_treatUnconfirmedOwnBid_asFirstBid() {
        assertThatCode(() -> policy.admit(visibleAuction(), VISIBLE_PHASE, amount("100.00"),
                bid("300.00", AuctionBidStatus.WITHDRAWN), null)).doesNotThrowAnyException();
    }

    @Test
    void admit_should_acceptBlindFirstBid_atBase_withoutComparingBest() {
        AuctionBidAdmission admission = policy.admit(blindAuction(), VISIBLE_PHASE, amount("100.00"), null,
                amount("500.00"));

        assertThat(admission.sealedPhase()).isTrue();
    }

    @Test
    void admit_should_acceptBlindImprovement_oneCentAboveOwn_whenIncrementIsMissing() {
        assertThatCode(() -> policy.admit(blindAuction(), VISIBLE_PHASE, amount("120.01"), bid("120.00"),
                amount("500.00"))).doesNotThrowAnyException();
    }

    @Test
    void admit_should_acceptBlindImprovement_oneCentAboveOwn_evenWithIncrement() {
        AuctionEntity auction = blindAuction();
        auction.setMinIncrement(amount("10.00"));

        assertThatCode(() -> policy.admit(auction, VISIBLE_PHASE, amount("120.01"), bid("120.00"),
                amount("500.00"))).doesNotThrowAnyException();
    }

    @Test
    void admit_should_rejectBlindImprovement_equalToOwn_whenIncrementIsMissing() {
        assertRejected(blindAuction(), VISIBLE_PHASE, "120.00", "120.00", "500.00",
                MarketErrorCode.MARKET_AUCTION_BID_NOT_ABOVE_OWN);
    }

    @Test
    void admit_should_acceptFinalImprovement_atFrozenBestPlusIncrement() {
        firstConfirmedAt(FINAL_PHASE_START.minusMinutes(1));
        frozenBest("200.00");

        assertThatCode(() -> policy.admit(visibleAuction(), FINAL_PHASE_START, amount("210.00"), bid("120.00"),
                amount("500.00"))).doesNotThrowAnyException();
    }

    @Test
    void admit_should_rejectFinalImprovement_belowFrozenBestPlusIncrement() {
        firstConfirmedAt(FINAL_PHASE_START.minusMinutes(1));
        frozenBest("200.00");

        assertRejected(visibleAuction(), FINAL_PHASE_START, "209.99", "120.00", "500.00",
                MarketErrorCode.MARKET_AUCTION_BID_FINAL_PHASE_INCREMENT_NOT_MET);
    }

    @Test
    void admit_should_fallBackToOwnAmount_when_frozenBestIsMissing() {
        firstConfirmedAt(FINAL_PHASE_START.minusMinutes(1));

        assertThatCode(() -> policy.admit(visibleAuction(), FINAL_PHASE_START, amount("130.00"), bid("120.00"),
                amount("500.00"))).doesNotThrowAnyException();
        assertRejected(visibleAuction(), FINAL_PHASE_START, "129.99", "120.00", "500.00",
                MarketErrorCode.MARKET_AUCTION_BID_FINAL_PHASE_INCREMENT_NOT_MET);
    }

    @Test
    void admit_should_rejectFinalFirstBid() {
        assertRejected(visibleAuction(), FINAL_PHASE_START, "500.00", null, "200.00",
                MarketErrorCode.MARKET_AUCTION_BID_FINAL_PHASE_NOT_ALLOWED);
    }

    @Test
    void admit_should_rejectFinalBid_when_ownBidIsNotConfirmed() {
        firstConfirmedAt(FINAL_PHASE_START.minusMinutes(1));

        assertThatThrownBy(() -> policy.admit(visibleAuction(), FINAL_PHASE_START, amount("500.00"),
                bid("120.00", AuctionBidStatus.RELEASED), amount("200.00")))
                .isInstanceOfSatisfying(AuctionBidAdmissionException.class, failure -> assertThat(failure.getCode())
                        .isEqualTo(MarketErrorCode.MARKET_AUCTION_BID_FINAL_PHASE_NOT_ALLOWED));
    }

    @Test
    void admit_should_rejectFinalBid_when_ownBidWasConfirmedAfterCutoff() {
        firstConfirmedAt(FINAL_PHASE_START.plusSeconds(1));
        frozenBest("200.00");

        assertRejected(visibleAuction(), FINAL_PHASE_START.plusMinutes(1), "500.00", "120.00", "200.00",
                MarketErrorCode.MARKET_AUCTION_BID_FINAL_PHASE_NOT_ALLOWED);
    }

    @Test
    void admit_should_queryFrozenBest_withLiveStatusesOnly() {
        firstConfirmedAt(FINAL_PHASE_START.minusMinutes(1));
        frozenBest("200.00");

        policy.admit(visibleAuction(), FINAL_PHASE_START, amount("210.00"), bid("120.00"), amount("500.00"));

        verify(revisions).findMaxLiveAmountByAuctionIdConfirmedUntil(
                AUCTION_ID, FINAL_PHASE_START, AuctionBidStatus.confirmed());
    }

    private void firstConfirmedAt(LocalDateTime confirmedAt) {
        when(revisions.findFirstByBidIdOrderByRevisionSequenceAsc(any())).thenReturn(Optional.of(
                AuctionBidRevisionEntity.confirmed(TestOrganizations.ORG_A, BID_ID, AUCTION_ID, 1L, 1L, amount("120.00"), confirmedAt)));
    }

    private void frozenBest(String value) {
        when(revisions.findMaxLiveAmountByAuctionIdConfirmedUntil(eq(AUCTION_ID), eq(FINAL_PHASE_START), any()))
                .thenReturn(Optional.of(amount(value)));
    }

    private static AuctionEntity visibleAuction() {
        AuctionEntity auction = baseAuction();
        auction.setMode(AuctionMode.VISIBLE);
        auction.setFinalPhaseMinutes(FINAL_PHASE_MINUTES);
        auction.setMinIncrement(amount("10.00"));
        return auction;
    }

    private static AuctionEntity blindAuction() {
        AuctionEntity auction = baseAuction();
        auction.setMode(AuctionMode.BLIND);
        auction.setFinalPhaseMinutes(null);
        auction.setMinIncrement(null);
        return auction;
    }

    private static AuctionEntity baseAuction() {
        AuctionEntity auction = new AuctionEntity();
        ReflectionTestUtils.setField(auction, "id", AUCTION_ID);
        auction.setStatus(AuctionStatus.OPEN);
        auction.setStartsAt(STARTS_AT);
        auction.setEndsAt(ENDS_AT);
        auction.setBaseAmount(amount("100.00"));
        return auction;
    }

    private static AuctionBidEntity bid(String value) {
        return bid(value, AuctionBidStatus.ACTIVE);
    }

    private static AuctionBidEntity bid(String value, AuctionBidStatus status) {
        AuctionBidEntity bid = AuctionBidEntity.place(baseAuction(), "student-1", amount(value));
        ReflectionTestUtils.setField(bid, "id", BID_ID);
        bid.setStatus(status);
        return bid;
    }

    private void assertRejected(AuctionEntity auction, LocalDateTime now, String requested,
                                String own, String best, MarketErrorCode code) {
        AuctionBidEntity ownBid = own == null ? null : bid(own);
        assertThatThrownBy(() -> policy.admit(auction, now, amount(requested), ownBid, amountOrNull(best)))
                .isInstanceOfSatisfying(AuctionBidAdmissionException.class,
                        failure -> assertThat(failure.getCode()).isEqualTo(code));
    }

    private static BigDecimal amount(String value) {
        return new BigDecimal(value);
    }

    private static BigDecimal amountOrNull(String value) {
        return value == null ? null : amount(value);
    }
}
