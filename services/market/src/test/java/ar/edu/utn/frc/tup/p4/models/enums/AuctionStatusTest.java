package ar.edu.utn.frc.tup.p4.models.enums;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DisplayName("Auction preparation and closing transitions (US-8394 T01, Task-8417)")
class AuctionStatusTest {

    /**
     * Hand-listed fixture of the defined transitions, independent of the enum's internal map.
     * Preparation edges follow the vault "Subasta" state diagram; OPEN to CANCELLED is DEC-014;
     * the closing edges out of OPEN are Task-8417;
     * the winner settlement edges (D2: charge first, then deliver) are Task-8418;
     * the closing and the administrator's edges (D2.4) are Task-8419.
     */
    private static Map<AuctionStatus, Set<AuctionStatus>> validFixture() {
        Map<AuctionStatus, Set<AuctionStatus>> fixture = new EnumMap<>(AuctionStatus.class);
        fixture.put(AuctionStatus.DRAFT, EnumSet.of(
                AuctionStatus.SCHEDULED, AuctionStatus.OPEN, AuctionStatus.CANCELLED));
        fixture.put(AuctionStatus.SCHEDULED, EnumSet.of(AuctionStatus.OPEN, AuctionStatus.CANCELLED));
        fixture.put(AuctionStatus.OPEN, EnumSet.of(
                AuctionStatus.CANCELLED, AuctionStatus.MARKED_DESERTED, AuctionStatus.EVALUATING_WINNER));
        // An archived cohort cancels a settling auction whose winner charge did not win (#357, Task #14266).
        fixture.put(AuctionStatus.EVALUATING_WINNER, EnumSet.of(
                AuctionStatus.CONFIRMING_LEDGER, AuctionStatus.CANCELLED));
        fixture.put(AuctionStatus.CONFIRMING_LEDGER, EnumSet.of(
                AuctionStatus.CREDITING_ITEM, AuctionStatus.FAILED_SETTLEMENT, AuctionStatus.CANCELLED));
        fixture.put(AuctionStatus.CREDITING_ITEM, EnumSet.of(
                AuctionStatus.RELEASING_LOSERS, AuctionStatus.FAILED_SETTLEMENT));
        fixture.put(AuctionStatus.RELEASING_LOSERS, EnumSet.of(AuctionStatus.CLOSED, AuctionStatus.CANCELLED));
        fixture.put(AuctionStatus.FAILED_SETTLEMENT, EnumSet.of(
                AuctionStatus.CONFIRMING_LEDGER, AuctionStatus.CREDITING_ITEM, AuctionStatus.RELEASING_LOSERS,
                AuctionStatus.CANCELLED));
        return fixture;
    }

    private static Stream<Arguments> validTransitions() {
        List<Arguments> args = new ArrayList<>();
        validFixture().forEach((source, targets) -> targets.forEach(target -> args.add(Arguments.of(source, target))));
        return args.stream();
    }

    private static Stream<Arguments> invalidTransitions() {
        Map<AuctionStatus, Set<AuctionStatus>> fixture = validFixture();
        List<Arguments> args = new ArrayList<>();
        for (AuctionStatus source : AuctionStatus.values()) {
            for (AuctionStatus target : AuctionStatus.values()) {
                if (!fixture.getOrDefault(source, Set.of()).contains(target)) {
                    args.add(Arguments.of(source, target));
                }
            }
        }
        return args.stream();
    }

    @ParameterizedTest(name = "{0} -> {1} is allowed")
    @MethodSource("validTransitions")
    void canTransitionTo_should_allow_when_pairIsDefined(AuctionStatus source, AuctionStatus target) {
        assertTrue(source.canTransitionTo(target));
    }

    @ParameterizedTest(name = "{0} -> {1} is rejected")
    @MethodSource("invalidTransitions")
    void canTransitionTo_should_reject_when_pairIsNotDefined(AuctionStatus source, AuctionStatus target) {
        assertFalse(source.canTransitionTo(target));
    }

    @ParameterizedTest
    @EnumSource(AuctionStatus.class)
    void canTransitionTo_should_reject_when_targetIsNull(AuctionStatus source) {
        assertFalse(source.canTransitionTo(null));
    }

    @ParameterizedTest
    @EnumSource(AuctionStatus.class)
    void canTransitionTo_should_reject_when_sourceIsMarkedDeserted(AuctionStatus target) {
        assertFalse(AuctionStatus.MARKED_DESERTED.canTransitionTo(target));
    }

    @ParameterizedTest
    @EnumSource(AuctionStatus.class)
    void isBeforeOpening_should_holdOnlyForDraftAndScheduled(AuctionStatus status) {
        boolean expected = status == AuctionStatus.DRAFT || status == AuctionStatus.SCHEDULED;
        assertEquals(expected, status.isBeforeOpening());
    }
}
