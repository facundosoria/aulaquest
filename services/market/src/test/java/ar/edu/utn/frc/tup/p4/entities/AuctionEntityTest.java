package ar.edu.utn.frc.tup.p4.entities;

import ar.edu.utn.frc.tup.p4.models.enums.AuctionMode;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("Auction lifecycle transitions in memory (US-8394 T01, Task-8417)")
class AuctionEntityTest {

    private static final LocalDateTime START = LocalDateTime.of(2026, 10, 25, 9, 0);

    @Test
    void schedule_should_moveDraftToScheduled_and_keepStart() {
        AuctionEntity auction = auction(AuctionStatus.DRAFT);

        auction.schedule(START);

        assertThat(auction.getStatus()).isEqualTo(AuctionStatus.SCHEDULED);
        assertThat(auction.getScheduledStartAt()).isEqualTo(START);
    }

    @Test
    void schedule_should_reject_when_startIsMissing() {
        AuctionEntity auction = auction(AuctionStatus.DRAFT);

        assertThatThrownBy(() -> auction.schedule(null)).isInstanceOf(IllegalArgumentException.class);
        assertThat(auction.getStatus()).isEqualTo(AuctionStatus.DRAFT);
        assertThat(auction.getScheduledStartAt()).isNull();
    }

    @ParameterizedTest
    @EnumSource(value = AuctionStatus.class, names = "DRAFT", mode = EnumSource.Mode.EXCLUDE)
    void schedule_should_reject_when_notDraft(AuctionStatus status) {
        AuctionEntity auction = auction(status);

        assertThatThrownBy(() -> auction.schedule(START)).isInstanceOf(IllegalStateException.class);
        assertThat(auction.getStatus()).isEqualTo(status);
        assertThat(auction.getScheduledStartAt()).isNull();
    }

    @Test
    void transitionTo_should_openScheduledAuction_and_keepItsSchedule() {
        AuctionEntity auction = auction(AuctionStatus.DRAFT);
        auction.schedule(START);

        auction.transitionTo(AuctionStatus.OPEN);

        assertThat(auction.getStatus()).isEqualTo(AuctionStatus.OPEN);
        assertThat(auction.getScheduledStartAt()).isEqualTo(START);
    }

    @Test
    void transitionTo_should_rejectUndefinedPair_and_keepStatus() {
        AuctionEntity auction = auction(AuctionStatus.OPEN);

        assertThatThrownBy(() -> auction.transitionTo(AuctionStatus.DRAFT))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("OPEN").hasMessageContaining("DRAFT");
        assertThat(auction.getStatus()).isEqualTo(AuctionStatus.OPEN);
    }

    @Test
    void transitionTo_should_reject_when_initialStatusIsMissing() {
        AuctionEntity auction = auction(null);

        assertThatThrownBy(() -> auction.transitionTo(AuctionStatus.OPEN))
                .isInstanceOf(IllegalStateException.class);
        assertThat(auction.getStatus()).isNull();
    }

    @ParameterizedTest
    @EnumSource(value = AuctionStatus.class, names = {"DRAFT", "SCHEDULED"})
    void revise_should_replacePreparation_when_beforeOpening(AuctionStatus status) {
        AuctionEntity auction = auction(status);
        AuctionEntity.Preparation values = new AuctionEntity.Preparation(AuctionMode.BLIND, 90, null, null,
                BigDecimal.TEN, true, true);

        auction.revise(values);

        assertThat(auction.preparation()).isEqualTo(values);
        assertThat(auction.getMode()).isEqualTo(AuctionMode.BLIND);
        assertThat(auction.getDurationMinutes()).isEqualTo(90);
        assertThat(auction.getFinalPhaseMinutes()).isNull();
        assertThat(auction.getBaseAmount()).isEqualTo(BigDecimal.TEN);
        assertThat(auction.isLosingBidsPay()).isTrue();
        assertThat(auction.isAllowRebidAfterWithdrawal()).isTrue();
        assertThat(auction.getStatus()).isEqualTo(status);
    }

    @ParameterizedTest
    @EnumSource(value = AuctionStatus.class, names = {"DRAFT", "SCHEDULED"}, mode = EnumSource.Mode.EXCLUDE)
    void revise_should_reject_when_notBeforeOpening(AuctionStatus status) {
        AuctionEntity auction = auction(status);
        auction.setMode(AuctionMode.VISIBLE);
        auction.setDurationMinutes(60);

        assertThatThrownBy(() -> auction.revise(new AuctionEntity.Preparation(AuctionMode.BLIND, 90, null, null,
                null, true, true))).isInstanceOf(IllegalStateException.class).hasMessageContaining(status.name());
        assertThat(auction.getMode()).isEqualTo(AuctionMode.VISIBLE);
        assertThat(auction.getDurationMinutes()).isEqualTo(60);
        assertThat(auction.isLosingBidsPay()).isFalse();
        assertThat(auction.isAllowRebidAfterWithdrawal()).isFalse();
    }

    @Test
    void allowRebidAfterWithdrawal_should_beFalse_when_neverSet() {
        AuctionEntity auction = auction(AuctionStatus.DRAFT);

        assertThat(auction.isAllowRebidAfterWithdrawal()).isFalse();
        assertThat(auction.preparation().allowRebidAfterWithdrawal()).isFalse();
    }

    @Test
    void revise_should_keepTheRebidFlagApart_fromLosingBidsPay() {
        AuctionEntity auction = auction(AuctionStatus.DRAFT);

        auction.revise(new AuctionEntity.Preparation(AuctionMode.BLIND, 90, null, null, null, false, true));

        assertThat(auction.isAllowRebidAfterWithdrawal()).isTrue();
        assertThat(auction.isLosingBidsPay()).isFalse();
    }

    @Test
    void cancelPending_should_beFalse_when_neverMarked() {
        assertThat(auction(AuctionStatus.CONFIRMING_LEDGER).isCancelPending()).isFalse();
    }

    @Test
    void markCancelPending_should_flagTheAuction_when_chargeIsInFlight() {
        AuctionEntity auction = auction(AuctionStatus.CONFIRMING_LEDGER);

        auction.markCancelPending();

        assertThat(auction.isCancelPending()).isTrue();
        assertThat(auction.getStatus()).isEqualTo(AuctionStatus.CONFIRMING_LEDGER);
    }

    @ParameterizedTest
    @EnumSource(value = AuctionStatus.class, names = "CONFIRMING_LEDGER", mode = EnumSource.Mode.EXCLUDE)
    void markCancelPending_should_reject_when_chargeIsNotInFlight(AuctionStatus status) {
        AuctionEntity auction = auction(status);

        assertThatThrownBy(auction::markCancelPending).isInstanceOf(IllegalStateException.class);
        assertThat(auction.isCancelPending()).isFalse();
    }

    @Test
    void losingBidsPay_should_beFalse_when_neverSet() {
        AuctionEntity auction = auction(AuctionStatus.DRAFT);

        assertThat(auction.isLosingBidsPay()).isFalse();
        assertThat(auction.preparation().losingBidsPay()).isFalse();
    }

    @Test
    void revise_should_reject_when_modeIsMissing() {
        AuctionEntity auction = auction(AuctionStatus.DRAFT);
        auction.setMode(AuctionMode.VISIBLE);

        assertThatThrownBy(() -> auction.revise(new AuctionEntity.Preparation(null, 90, null, null, null, false, false)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(auction.getMode()).isEqualTo(AuctionMode.VISIBLE);
    }

    @Test
    void reschedule_should_moveTheStart_when_scheduled() {
        AuctionEntity auction = auction(AuctionStatus.DRAFT);
        auction.schedule(START);

        auction.reschedule(START.plusDays(1));

        assertThat(auction.getScheduledStartAt()).isEqualTo(START.plusDays(1));
        assertThat(auction.getStatus()).isEqualTo(AuctionStatus.SCHEDULED);
    }

    @Test
    void reschedule_should_reject_when_draftOrStartMissing() {
        AuctionEntity draft = auction(AuctionStatus.DRAFT);
        AuctionEntity scheduled = auction(AuctionStatus.DRAFT);
        scheduled.schedule(START);

        assertThatThrownBy(() -> draft.reschedule(START)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> scheduled.reschedule(null)).isInstanceOf(IllegalArgumentException.class);
        assertThat(draft.getScheduledStartAt()).isNull();
        assertThat(scheduled.getScheduledStartAt()).isEqualTo(START);
    }

    @Test
    void closeAsDeserted_should_markExpiredOpenAuction_and_recordClosingMoment() {
        AuctionEntity auction = open(START);

        auction.closeAsDeserted(START.plusSeconds(5));

        assertThat(auction.getStatus()).isEqualTo(AuctionStatus.MARKED_DESERTED);
        assertThat(auction.getClosedAt()).isEqualTo(START.plusSeconds(5));
    }

    @Test
    void closeForWinnerEvaluation_should_moveExpiredOpenAuction_and_recordClosingMoment() {
        AuctionEntity auction = open(START);

        auction.closeForWinnerEvaluation(START);

        assertThat(auction.getStatus()).isEqualTo(AuctionStatus.EVALUATING_WINNER);
        assertThat(auction.getClosedAt()).isEqualTo(START);
    }

    @Test
    void close_should_reject_when_endIsStillAhead() {
        AuctionEntity deserted = open(START);
        AuctionEntity withBids = open(START);

        assertThatThrownBy(() -> deserted.closeAsDeserted(START.minusNanos(1000)))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> withBids.closeForWinnerEvaluation(START.minusMinutes(1)))
                .isInstanceOf(IllegalStateException.class);
        assertThat(deserted.getStatus()).isEqualTo(AuctionStatus.OPEN);
        assertThat(withBids.getStatus()).isEqualTo(AuctionStatus.OPEN);
        assertThat(deserted.getClosedAt()).isNull();
        assertThat(withBids.getClosedAt()).isNull();
    }

    @Test
    void close_should_reject_when_endIsMissing() {
        AuctionEntity auction = open(null);

        assertThatThrownBy(() -> auction.closeAsDeserted(START)).isInstanceOf(IllegalStateException.class);
        assertThat(auction.getStatus()).isEqualTo(AuctionStatus.OPEN);
    }

    @Test
    void close_should_reject_when_nowIsMissing() {
        AuctionEntity auction = open(START);

        assertThatThrownBy(() -> auction.closeAsDeserted(null)).isInstanceOf(IllegalArgumentException.class);
        assertThat(auction.getStatus()).isEqualTo(AuctionStatus.OPEN);
    }

    @ParameterizedTest
    @EnumSource(value = AuctionStatus.class, names = "OPEN", mode = EnumSource.Mode.EXCLUDE)
    void close_should_reject_when_notOpen(AuctionStatus status) {
        AuctionEntity deserted = auction(status);
        deserted.setEndsAt(START);
        AuctionEntity withBids = auction(status);
        withBids.setEndsAt(START);

        assertThatThrownBy(() -> deserted.closeAsDeserted(START)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(String.valueOf(status));
        assertThatThrownBy(() -> withBids.closeForWinnerEvaluation(START))
                .isInstanceOf(IllegalStateException.class);
        assertThat(deserted.getStatus()).isEqualTo(status);
        assertThat(withBids.getStatus()).isEqualTo(status);
        assertThat(deserted.getClosedAt()).isNull();
    }

    @Test
    void recordWinner_should_storeTheBidAndAmount_when_theAuctionIsEvaluatingItsWinner() {
        AuctionEntity auction = auction(AuctionStatus.EVALUATING_WINNER);

        boolean changed = auction.recordWinner(7L, new BigDecimal("120.00"));

        assertThat(changed).isTrue();
        assertThat(auction.getWinnerBidId()).isEqualTo(7L);
        assertThat(auction.getFinalAmount()).isEqualByComparingTo("120.00");
        assertThat(auction.getStatus()).isEqualTo(AuctionStatus.EVALUATING_WINNER);
    }

    @Test
    void recordWinner_should_changeNothing_when_theSameWinnerIsRecordedAgain() {
        AuctionEntity auction = auction(AuctionStatus.EVALUATING_WINNER);
        auction.recordWinner(7L, new BigDecimal("120.00"));

        boolean changed = auction.recordWinner(7L, new BigDecimal("120.0"));

        assertThat(changed).isFalse();
        assertThat(auction.getWinnerBidId()).isEqualTo(7L);
    }

    @Test
    void recordWinner_should_reject_when_anotherWinnerOrAmountWasAlreadyRecorded() {
        AuctionEntity auction = auction(AuctionStatus.EVALUATING_WINNER);
        auction.recordWinner(7L, new BigDecimal("120.00"));

        assertThatThrownBy(() -> auction.recordWinner(8L, new BigDecimal("120.00")))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> auction.recordWinner(7L, new BigDecimal("121.00")))
                .isInstanceOf(IllegalStateException.class);
        assertThat(auction.getWinnerBidId()).isEqualTo(7L);
        assertThat(auction.getFinalAmount()).isEqualByComparingTo("120.00");
    }

    @ParameterizedTest
    @EnumSource(value = AuctionStatus.class, names = "EVALUATING_WINNER", mode = EnumSource.Mode.EXCLUDE)
    void recordWinner_should_reject_when_theAuctionIsNotEvaluatingItsWinner(AuctionStatus status) {
        AuctionEntity auction = auction(status);

        assertThatThrownBy(() -> auction.recordWinner(7L, BigDecimal.TEN))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining(String.valueOf(status));
        assertThat(auction.getWinnerBidId()).isNull();
        assertThat(auction.getFinalAmount()).isNull();
    }

    @Test
    void recordWinner_should_reject_when_theBidOrTheAmountIsInvalid() {
        AuctionEntity auction = auction(AuctionStatus.EVALUATING_WINNER);

        assertThatThrownBy(() -> auction.recordWinner(null, BigDecimal.TEN))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> auction.recordWinner(7L, null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> auction.recordWinner(7L, BigDecimal.ZERO))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static AuctionEntity open(LocalDateTime endsAt) {
        AuctionEntity auction = auction(AuctionStatus.OPEN);
        auction.setEndsAt(endsAt);
        return auction;
    }

    @Test
    @DisplayName("A draft may move its lot to another source offer (tpi-market#450)")
    void beforeUpdate_should_letADraftChangeItsSourceOffer() {
        AuctionEntity auction = auction(AuctionStatus.DRAFT);
        auction.rememberSnapshot();
        auction.setSourceOfferId(42L);

        auction.beforeUpdate();

        assertThat(auction.getSourceOfferId()).isEqualTo(42L);
    }

    @ParameterizedTest
    @EnumSource(value = AuctionStatus.class, names = {"SCHEDULED", "OPEN"})
    void beforeUpdate_should_reject_aSourceOfferChange_onceNotADraft(AuctionStatus status) {
        AuctionEntity auction = auction(status);
        auction.setSourceOfferId(7L);
        auction.rememberSnapshot();
        auction.setSourceOfferId(42L);

        assertThatThrownBy(auction::beforeUpdate)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("provenance");
    }

    private static AuctionEntity auction(AuctionStatus status) {
        AuctionEntity auction = new AuctionEntity();
        auction.setOrganizationId(TestOrganizations.ORG_A);
        auction.setStatus(status);
        return auction;
    }
}
