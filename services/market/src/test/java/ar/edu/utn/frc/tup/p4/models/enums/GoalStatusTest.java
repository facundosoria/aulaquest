package ar.edu.utn.frc.tup.p4.models.enums;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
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

class GoalStatusTest {

    /**
     * Hand-listed fixture of the 9 canonical valid transitions (US-9464 CA1, section 4.1).
     * Independent from {@code GoalStatus}'s internal map to ensure genuine validation.
     */
    private static Map<GoalStatus, Set<GoalStatus>> validFixture() {
        Map<GoalStatus, Set<GoalStatus>> fixture = new EnumMap<>(GoalStatus.class);
        fixture.put(GoalStatus.DRAFT, EnumSet.of(GoalStatus.OPEN));
        fixture.put(GoalStatus.OPEN, EnumSet.of(
                GoalStatus.SETTLING,
                GoalStatus.FAILED,
                GoalStatus.FORFEITING,
                GoalStatus.CANCELLED));
        fixture.put(GoalStatus.SETTLING, EnumSet.of(
                GoalStatus.FUNDED,
                GoalStatus.OPEN,
                GoalStatus.FAILED,
                GoalStatus.CANCELLED,
                GoalStatus.FORFEITING));
        fixture.put(GoalStatus.FORFEITING, EnumSet.of(GoalStatus.FAILED, GoalStatus.CANCELLED));
        fixture.put(GoalStatus.FUNDED, EnumSet.noneOf(GoalStatus.class));
        fixture.put(GoalStatus.FAILED, EnumSet.noneOf(GoalStatus.class));
        fixture.put(GoalStatus.CANCELLED, EnumSet.noneOf(GoalStatus.class));
        return fixture;
    }

    private static Stream<Arguments> validTransitions() {
        List<Arguments> args = new ArrayList<>();
        for (Map.Entry<GoalStatus, Set<GoalStatus>> entry : validFixture().entrySet()) {
            for (GoalStatus target : entry.getValue()) {
                args.add(Arguments.of(entry.getKey(), target));
            }
        }
        return args.stream();
    }

    private static Stream<Arguments> invalidTransitions() {
        Map<GoalStatus, Set<GoalStatus>> fixture = validFixture();
        List<Arguments> args = new ArrayList<>();
        for (GoalStatus from : GoalStatus.values()) {
            for (GoalStatus target : GoalStatus.values()) {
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
    void canTransitionTo_shouldReturnTrue_whenPairIsCanonicalValid(GoalStatus from, GoalStatus target) {
        assertTrue(from.canTransitionTo(target));
    }

    @ParameterizedTest(name = "{0} -> {1} is an invalid transition")
    @MethodSource("invalidTransitions")
    @DisplayName("canTransitionTo returns false for every non-canonical pair, including self-transitions")
    void canTransitionTo_shouldReturnFalse_whenPairIsNotCanonicalValid(GoalStatus from, GoalStatus target) {
        assertFalse(from.canTransitionTo(target));
    }

    @Test
    @DisplayName("canTransitionTo returns false when target is null")
    void canTransitionTo_shouldReturnFalse_whenTargetIsNull() {
        for (GoalStatus status : GoalStatus.values()) {
            assertFalse(status.canTransitionTo(null));
        }
    }

    @Test
    @DisplayName("GoalStatus exposes exactly 7 constants")
    void shouldExposeSevenConstants() {
        assertEquals(7, GoalStatus.values().length);
    }

    @Test
    @DisplayName("Exactly 12 ordered pairs are valid and 37 are invalid")
    void shouldHaveTwelveValidAndThirtySevenInvalidPairs() {
        assertEquals(12, validTransitions().count());
        assertEquals(37, invalidTransitions().count());
    }

    @Test
    @DisplayName("isTerminal returns true for terminal states (FUNDED, FAILED, CANCELLED)")
    void isTerminal_shouldReturnTrue_forTerminalStates() {
        assertTrue(GoalStatus.FUNDED.isTerminal());
        assertTrue(GoalStatus.FAILED.isTerminal());
        assertTrue(GoalStatus.CANCELLED.isTerminal());
    }

    @Test
    @DisplayName("isTerminal returns false for non-terminal states (DRAFT, OPEN, SETTLING, FORFEITING)")
    void isTerminal_shouldReturnFalse_forNonTerminalStates() {
        assertFalse(GoalStatus.DRAFT.isTerminal());
        assertFalse(GoalStatus.OPEN.isTerminal());
        assertFalse(GoalStatus.SETTLING.isTerminal());
        assertFalse(GoalStatus.FORFEITING.isTerminal());
    }
}
