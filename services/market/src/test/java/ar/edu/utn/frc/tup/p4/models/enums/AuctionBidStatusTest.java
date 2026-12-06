package ar.edu.utn.frc.tup.p4.models.enums;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("Confirmed auction bids decide the closing outcome (Task-8417)")
class AuctionBidStatusTest {

    @ParameterizedTest
    @EnumSource(value = AuctionBidStatus.class, names = {"ACTIVE", "OUTBID", "WINNING"})
    void isConfirmed_should_hold_when_theHoldWasGranted(AuctionBidStatus status) {
        assertThat(status.isConfirmed()).isTrue();
    }

    @ParameterizedTest
    @EnumSource(value = AuctionBidStatus.class, names = {"HOLD_REQUESTED", "RELEASED", "REJECTED"})
    void isConfirmed_should_notHold_when_theBidHoldsNoCoins(AuctionBidStatus status) {
        assertThat(status.isConfirmed()).isFalse();
    }

    @Test
    void isConfirmed_should_notHold_when_theStudentWithdrewTheBid() {
        assertThat(AuctionBidStatus.WITHDRAWN.isConfirmed()).isFalse();
        assertThat(AuctionBidStatus.confirmed()).doesNotContain(AuctionBidStatus.WITHDRAWN);
    }

    @Test
    void confirmed_should_listExactlyTheConfirmedStates_asAReadOnlySet() {
        assertThat(AuctionBidStatus.confirmed()).containsExactlyInAnyOrder(
                AuctionBidStatus.ACTIVE, AuctionBidStatus.OUTBID, AuctionBidStatus.WINNING);
        assertThatThrownBy(() -> AuctionBidStatus.confirmed().add(AuctionBidStatus.REJECTED))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
