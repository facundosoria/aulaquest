package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionMode;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionPhase;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pure unit tests of the server-clock auction phase policy (US-8396 T01 / Task-8415).
 */
@DisplayName("Auction phase policy (US-8396 T01)")
class AuctionPhasePolicyTest {

    private static final LocalDateTime ENDS_AT = LocalDateTime.parse("2026-10-19T12:00:00");
    private static final int FINAL_MINUTES = 30;
    private static final LocalDateTime THRESHOLD = ENDS_AT.minusMinutes(FINAL_MINUTES);

    /**
     * Builds an unsaved auction with only the fields the policy reads.
     *
     * @param mode              auction mode, or {@code null} for the defensive row
     * @param endsAt            closing instant, or {@code null} for missing data
     * @param finalPhaseMinutes final phase length, or {@code null} for missing data
     * @return the auction under test
     */
    private static AuctionEntity auction(AuctionMode mode, LocalDateTime endsAt, Integer finalPhaseMinutes) {
        AuctionEntity auction = new AuctionEntity();
        auction.setMode(mode);
        auction.setEndsAt(endsAt);
        auction.setFinalPhaseMinutes(finalPhaseMinutes);
        return auction;
    }

    /**
     * Instants around the threshold and the close of a complete visible-mode auction.
     *
     * @return pairs of instant and expected phase
     */
    static Stream<Arguments> visibleModeInstants() {
        return Stream.of(
                Arguments.of(THRESHOLD.minusHours(1), AuctionPhase.VISIBLE),
                Arguments.of(THRESHOLD.minusNanos(1), AuctionPhase.VISIBLE),
                Arguments.of(THRESHOLD, AuctionPhase.FINAL_BLIND),
                Arguments.of(THRESHOLD.plusNanos(1), AuctionPhase.FINAL_BLIND),
                Arguments.of(ENDS_AT.minusNanos(1), AuctionPhase.FINAL_BLIND),
                Arguments.of(ENDS_AT, AuctionPhase.FINAL_BLIND),
                Arguments.of(ENDS_AT.plusHours(1), AuctionPhase.FINAL_BLIND));
    }

    /**
     * Instants before, at and after the threshold and the close.
     *
     * @return instants where the phase must not depend on time
     */
    static Stream<LocalDateTime> anyInstant() {
        return Stream.of(THRESHOLD.minusHours(1), THRESHOLD, THRESHOLD.plusNanos(1), ENDS_AT, ENDS_AT.plusHours(1));
    }

    @ParameterizedTest
    @MethodSource("visibleModeInstants")
    void phaseAt_should_switchToFinalBlindAtTheInclusiveThreshold_when_visibleModeIsComplete(
            LocalDateTime now, AuctionPhase expected) {
        assertThat(AuctionPhasePolicy.phaseAt(auction(AuctionMode.VISIBLE, ENDS_AT, FINAL_MINUTES), now))
                .isEqualTo(expected);
    }

    @ParameterizedTest
    @MethodSource("anyInstant")
    void phaseAt_should_alwaysBeBlind_when_modeIsBlind(LocalDateTime now) {
        assertThat(AuctionPhasePolicy.phaseAt(auction(AuctionMode.BLIND, ENDS_AT, FINAL_MINUTES), now))
                .isEqualTo(AuctionPhase.BLIND);
        assertThat(AuctionPhasePolicy.phaseAt(auction(AuctionMode.BLIND, ENDS_AT, null), now))
                .isEqualTo(AuctionPhase.BLIND);
    }

    @ParameterizedTest
    @MethodSource("anyInstant")
    void phaseAt_should_failClosedToBlind_when_visibleModeLacksEndsAt(LocalDateTime now) {
        assertThat(AuctionPhasePolicy.phaseAt(auction(AuctionMode.VISIBLE, null, FINAL_MINUTES), now))
                .isEqualTo(AuctionPhase.BLIND);
    }

    @ParameterizedTest
    @MethodSource("anyInstant")
    void phaseAt_should_failClosedToBlind_when_visibleModeLacksFinalPhaseMinutes(LocalDateTime now) {
        assertThat(AuctionPhasePolicy.phaseAt(auction(AuctionMode.VISIBLE, ENDS_AT, null), now))
                .isEqualTo(AuctionPhase.BLIND);
    }

    @ParameterizedTest
    @MethodSource("anyInstant")
    void phaseAt_should_failClosedToBlind_when_visibleModeLacksBothValues(LocalDateTime now) {
        assertThat(AuctionPhasePolicy.phaseAt(auction(AuctionMode.VISIBLE, null, null), now))
                .isEqualTo(AuctionPhase.BLIND);
    }

    @ParameterizedTest
    @MethodSource("anyInstant")
    void phaseAt_should_failClosedToBlind_when_modeIsNullDefensively(LocalDateTime now) {
        assertThat(AuctionPhasePolicy.phaseAt(auction(null, ENDS_AT, FINAL_MINUTES), now))
                .isEqualTo(AuctionPhase.BLIND);
    }

    @Test
    void finalPhaseStart_should_beEndsAtMinusTheFinalMinutes_when_visibleModeIsComplete() {
        assertThat(AuctionPhasePolicy.finalPhaseStart(auction(AuctionMode.VISIBLE, ENDS_AT, FINAL_MINUTES)))
                .contains(LocalDateTime.parse("2026-10-19T11:30:00"));
    }

    @Test
    void finalPhaseStart_should_beEmpty_when_blindMode() {
        assertThat(AuctionPhasePolicy.finalPhaseStart(auction(AuctionMode.BLIND, ENDS_AT, FINAL_MINUTES)))
                .isEmpty();
    }

    @Test
    void finalPhaseStart_should_beEmpty_when_visibleModeLacksEndsAt() {
        assertThat(AuctionPhasePolicy.finalPhaseStart(auction(AuctionMode.VISIBLE, null, FINAL_MINUTES)))
                .isEmpty();
    }

    @Test
    void finalPhaseStart_should_beEmpty_when_visibleModeLacksFinalPhaseMinutes() {
        assertThat(AuctionPhasePolicy.finalPhaseStart(auction(AuctionMode.VISIBLE, ENDS_AT, null)))
                .isEmpty();
    }

    @ParameterizedTest
    @EnumSource(AuctionPhase.class)
    void hidesOtherBids_should_beFalseOnlyForVisible(AuctionPhase phase) {
        assertThat(phase.hidesOtherBids()).isEqualTo(phase != AuctionPhase.VISIBLE);
    }

    @Test
    void policy_should_notModifyTheAuction_when_resolvingThePhaseInsideTheFinalPhase() {
        AuctionEntity auction = auction(AuctionMode.VISIBLE, ENDS_AT, FINAL_MINUTES);

        AuctionPhase phase = AuctionPhasePolicy.phaseAt(auction, THRESHOLD.plusMinutes(1));
        Optional<LocalDateTime> start = AuctionPhasePolicy.finalPhaseStart(auction);

        assertThat(phase).isEqualTo(AuctionPhase.FINAL_BLIND);
        assertThat(start).contains(THRESHOLD);
        assertThat(auction.getEndsAt()).isEqualTo(ENDS_AT);
        assertThat(auction.getFinalPhaseMinutes()).isEqualTo(FINAL_MINUTES);
        assertThat(auction.getMode()).isEqualTo(AuctionMode.VISIBLE);
    }
}
