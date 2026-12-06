package ar.edu.utn.frc.tup.p4.models.enums;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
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

class GoalContributionStatusTest {

    /**
     * Hand-listed fixture of the 7 canonical valid transitions (US-9464 CA2, section 4.2).
     * Independent from {@code GoalContributionStatus}'s internal map to ensure genuine validation.
     */
    private static Map<GoalContributionStatus, Set<GoalContributionStatus>> validFixture() {
        Map<GoalContributionStatus, Set<GoalContributionStatus>> fixture = new EnumMap<>(GoalContributionStatus.class);
        fixture.put(GoalContributionStatus.HOLD_REQUESTED, EnumSet.of(
                GoalContributionStatus.HELD,
                GoalContributionStatus.REJECTED));
        fixture.put(GoalContributionStatus.REJECTED, EnumSet.of(
                GoalContributionStatus.HOLD_REQUESTED));
        fixture.put(GoalContributionStatus.HELD, EnumSet.of(
                GoalContributionStatus.INCREASE_REQUESTED,
                GoalContributionStatus.CHARGED,
                GoalContributionStatus.RELEASED));
        fixture.put(GoalContributionStatus.INCREASE_REQUESTED, EnumSet.of(
                GoalContributionStatus.HELD));
        fixture.put(GoalContributionStatus.CHARGED, EnumSet.noneOf(GoalContributionStatus.class));
        fixture.put(GoalContributionStatus.RELEASED, EnumSet.noneOf(GoalContributionStatus.class));
        return fixture;
    }

    private static Stream<Arguments> validTransitions() {
        List<Arguments> args = new ArrayList<>();
        for (Map.Entry<GoalContributionStatus, Set<GoalContributionStatus>> entry : validFixture().entrySet()) {
            for (GoalContributionStatus target : entry.getValue()) {
                args.add(Arguments.of(entry.getKey(), target));
            }
        }
        return args.stream();
    }

    private static Stream<Arguments> invalidTransitions() {
        Map<GoalContributionStatus, Set<GoalContributionStatus>> fixture = validFixture();
        List<Arguments> args = new ArrayList<>();
        for (GoalContributionStatus from : GoalContributionStatus.values()) {
            for (GoalContributionStatus target : GoalContributionStatus.values()) {
                if (!fixture.get(from).contains(target)) {
                    args.add(Arguments.of(from, target));
                }
            }
        }
        return args.stream();
    }

    @ParameterizedTest(name = "{0} -> {1} is a valid transition")
    @MethodSource("validTransitions")
    @DisplayName("canTransitionTo returns true for every canonical valid pair")
    void canTransitionTo_shouldReturnTrue_whenPairIsCanonicalValid(
            GoalContributionStatus from, GoalContributionStatus target) {
        assertTrue(from.canTransitionTo(target));
    }

    @ParameterizedTest(name = "{0} -> {1} is an invalid transition")
    @MethodSource("invalidTransitions")
    @DisplayName("canTransitionTo returns false for every non-canonical pair, including self-transitions")
    void canTransitionTo_shouldReturnFalse_whenPairIsNotCanonicalValid(
            GoalContributionStatus from,
            GoalContributionStatus target) {
        assertFalse(from.canTransitionTo(target));
    }

    @Test
    @DisplayName("canTransitionTo returns false when target is null")
    void canTransitionTo_shouldReturnFalse_whenTargetIsNull() {
        for (GoalContributionStatus status : GoalContributionStatus.values()) {
            assertFalse(status.canTransitionTo(null));
        }
    }

    @Test
    @DisplayName("GoalContributionStatus exposes exactly 6 constants")
    void shouldExposeSixConstants() {
        assertEquals(6, GoalContributionStatus.values().length);
    }

    @Test
    @DisplayName("Exactly 7 ordered pairs are valid and 29 are invalid")
    void shouldHaveSevenValidAndTwentyNineInvalidPairs() {
        assertEquals(7, validTransitions().count());
        assertEquals(29, invalidTransitions().count());
    }

    @Test
    @DisplayName("isTerminal returns true for terminal states (CHARGED, RELEASED)")
    void isTerminal_shouldReturnTrue_forTerminalStates() {
        assertTrue(GoalContributionStatus.CHARGED.isTerminal());
        assertTrue(GoalContributionStatus.RELEASED.isTerminal());
    }

    @Test
    @DisplayName("isTerminal returns false for non-terminal states (HOLD_REQUESTED, HELD, INCREASE_REQUESTED, REJECTED)")
    void isTerminal_shouldReturnFalse_forNonTerminalStates() {
        assertFalse(GoalContributionStatus.HOLD_REQUESTED.isTerminal());
        assertFalse(GoalContributionStatus.HELD.isTerminal());
        assertFalse(GoalContributionStatus.INCREASE_REQUESTED.isTerminal());
        assertFalse(GoalContributionStatus.REJECTED.isTerminal());
    }

    @ParameterizedTest
    @EnumSource(GoalContributionStatus.class)
    @DisplayName("isInFlight returns true only for HOLD_REQUESTED and INCREASE_REQUESTED")
    void isInFlight_shouldReturnTrueOnlyForHoldRequestedAndIncreaseRequested(GoalContributionStatus status) {
        if (status == GoalContributionStatus.HOLD_REQUESTED || status == GoalContributionStatus.INCREASE_REQUESTED) {
            assertTrue(status.isInFlight());
        } else {
            assertFalse(status.isInFlight());
        }
    }
}
