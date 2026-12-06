package ar.edu.utn.frc.tup.p4.models.enums;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Role-aware best-bid visibility (US-8396 T01 / Task-8415)")
class BestBidVisibilityTest {

    @ParameterizedTest
    @EnumSource(AuctionPhase.class)
    void of_should_revealTheLiveBest_when_theCallerIsStaff_inEveryPhase(AuctionPhase phase) {
        assertThat(BestBidVisibility.of(phase, true)).isEqualTo(BestBidVisibility.LIVE);
    }

    @ParameterizedTest
    @EnumSource(value = AuctionPhase.class, names = "VISIBLE")
    void of_should_revealTheLiveBest_when_aStudentReadsTheVisiblePhase(AuctionPhase phase) {
        assertThat(BestBidVisibility.of(phase, false)).isEqualTo(BestBidVisibility.LIVE);
    }

    @ParameterizedTest
    @EnumSource(value = AuctionPhase.class, names = "BLIND")
    void of_should_hideTheBest_when_aStudentReadsABlindPhase(AuctionPhase phase) {
        assertThat(BestBidVisibility.of(phase, false)).isEqualTo(BestBidVisibility.HIDDEN);
    }

    @ParameterizedTest
    @EnumSource(value = AuctionPhase.class, names = "FINAL_BLIND")
    void of_should_freezeTheBest_when_aStudentReadsTheFinalBlindPhase(AuctionPhase phase) {
        assertThat(BestBidVisibility.of(phase, false)).isEqualTo(BestBidVisibility.FROZEN);
    }

    @ParameterizedTest
    @EnumSource(AuctionPhase.class)
    void of_should_neverRevealASealedPhase_unlessTheStaffFlagIsExplicit(AuctionPhase phase) {
        boolean sealed = phase.hidesOtherBids();

        assertThat(BestBidVisibility.of(phase, false) == BestBidVisibility.LIVE).isEqualTo(!sealed);
        assertThat(BestBidVisibility.of(phase, true)).isEqualTo(BestBidVisibility.LIVE);
    }
}
