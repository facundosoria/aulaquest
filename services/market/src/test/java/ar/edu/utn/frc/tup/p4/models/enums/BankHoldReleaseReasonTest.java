package ar.edu.utn.frc.tup.p4.models.enums;

import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Unit tests for {@link BankHoldReleaseReason} (US-5193 T08; US-9473 T04
 * adds the collective late-contribution reason).
 */
class BankHoldReleaseReasonTest {

    @ParameterizedTest(name = "canonical code \"{0}\" resolves to itself")
    @EnumSource(BankHoldReleaseReason.class)
    @DisplayName("Given a canonical Accounting wire code, when fromWireCode is called, then it resolves to itself")
    void resolvesCanonicalCodeToItself(BankHoldReleaseReason reason) {
        assertThat(BankHoldReleaseReason.fromWireCode(reason.name())).contains(reason);
    }

    private static Stream<Arguments> mixedCaseCodes() {
        return Stream.of(
                Arguments.of("auction_lost", BankHoldReleaseReason.AUCTION_LOST),
                Arguments.of("Auction_Cancelled", BankHoldReleaseReason.AUCTION_CANCELLED),
                Arguments.of("purchase_not_completed", BankHoldReleaseReason.PURCHASE_NOT_COMPLETED),
                Arguments.of("collective_goal_not_reached", BankHoldReleaseReason.COLLECTIVE_GOAL_NOT_REACHED),
                Arguments.of("Collective_Cancelled", BankHoldReleaseReason.COLLECTIVE_CANCELLED),
                Arguments.of("collective_Late_Contribution", BankHoldReleaseReason.COLLECTIVE_LATE_CONTRIBUTION),
                Arguments.of("auction_bid_withdrawn", BankHoldReleaseReason.AUCTION_BID_WITHDRAWN));
    }

    @ParameterizedTest(name = "mixed-case code \"{0}\" resolves to {1}")
    @MethodSource("mixedCaseCodes")
    @DisplayName("Given a wire code in a different case, when fromWireCode is called, then it resolves correctly")
    void resolvesMixedCaseCode(String wireCode, BankHoldReleaseReason expected) {
        assertThat(BankHoldReleaseReason.fromWireCode(wireCode)).contains(expected);
    }

    private static Stream<Arguments> whitespacePaddedCodes() {
        return Stream.of(
                Arguments.of("  AUCTION_CANCELLED  ", BankHoldReleaseReason.AUCTION_CANCELLED),
                Arguments.of("\tpurchase_not_completed\n", BankHoldReleaseReason.PURCHASE_NOT_COMPLETED),
                Arguments.of("  COLLECTIVE_GOAL_NOT_REACHED  ", BankHoldReleaseReason.COLLECTIVE_GOAL_NOT_REACHED),
                Arguments.of("\tcollective_cancelled\n", BankHoldReleaseReason.COLLECTIVE_CANCELLED),
                Arguments.of(" collective_late_contribution ", BankHoldReleaseReason.COLLECTIVE_LATE_CONTRIBUTION),
                Arguments.of("  Auction_Bid_Withdrawn  ", BankHoldReleaseReason.AUCTION_BID_WITHDRAWN));
    }

    @ParameterizedTest(name = "whitespace-padded code resolves to {1}")
    @MethodSource("whitespacePaddedCodes")
    @DisplayName("Given a wire code padded with whitespace, when fromWireCode is called, then it resolves correctly")
    void resolvesWhitespacePaddedCode(String wireCode, BankHoldReleaseReason expected) {
        assertThat(BankHoldReleaseReason.fromWireCode(wireCode)).contains(expected);
    }

    @ParameterizedTest(name = "null wire code resolves to empty")
    @NullSource
    @DisplayName("Given a null wire code, when fromWireCode is called, then it resolves to empty")
    void resolvesNullToEmpty(String wireCode) {
        assertThat(BankHoldReleaseReason.fromWireCode(wireCode)).isEmpty();
    }

    @ParameterizedTest(name = "blank wire code \"{0}\" resolves to empty")
    @ValueSource(strings = {"", "   ", "\t"})
    @DisplayName("Given a blank wire code, when fromWireCode is called, then it resolves to empty")
    void resolvesBlankToEmpty(String wireCode) {
        assertThat(BankHoldReleaseReason.fromWireCode(wireCode)).isEmpty();
    }

    @ParameterizedTest(name = "unrecognized wire code \"{0}\" resolves to empty")
    @ValueSource(strings = {"ITEM_PROVISION_FAILED", "TTL_EXPIRED", "UNKNOWN"})
    @DisplayName("Given an unrecognized wire code, when fromWireCode is called, then it resolves to empty")
    void resolvesUnrecognizedToEmpty(String wireCode) {
        assertThat(BankHoldReleaseReason.fromWireCode(wireCode)).isEmpty();
    }

    @Test
    @DisplayName("Given the hold release-reason vocabulary, when its constants are inspected, then exactly seven exist")
    void hasExactlySevenConstants() {
        assertThat(BankHoldReleaseReason.values()).hasSize(7)
                .contains(BankHoldReleaseReason.AUCTION_BID_WITHDRAWN);
    }
}
