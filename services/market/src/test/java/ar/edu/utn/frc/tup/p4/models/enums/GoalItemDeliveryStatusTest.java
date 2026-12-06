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

class GoalItemDeliveryStatusTest {

    /**
     * Hand-listed fixture of the 4 canonical valid transitions (US-9464 CA2, section 4.2; US-9474 T04).
     * Independent from {@code GoalItemDeliveryStatus}'s internal map to ensure genuine validation.
     */
    private static Map<GoalItemDeliveryStatus, Set<GoalItemDeliveryStatus>> validFixture() {
        Map<GoalItemDeliveryStatus, Set<GoalItemDeliveryStatus>> fixture = new EnumMap<>(GoalItemDeliveryStatus.class);
        fixture.put(GoalItemDeliveryStatus.NOT_APPLICABLE, EnumSet.noneOf(GoalItemDeliveryStatus.class));
        fixture.put(GoalItemDeliveryStatus.PENDING, EnumSet.of(GoalItemDeliveryStatus.ITEM_REQUESTED));
        fixture.put(GoalItemDeliveryStatus.ITEM_REQUESTED, EnumSet.of(
                GoalItemDeliveryStatus.ITEM_CREDITED,
                GoalItemDeliveryStatus.ITEM_FAILED));
        fixture.put(GoalItemDeliveryStatus.ITEM_CREDITED, EnumSet.noneOf(GoalItemDeliveryStatus.class));
        fixture.put(GoalItemDeliveryStatus.ITEM_FAILED, EnumSet.of(GoalItemDeliveryStatus.ITEM_CREDITED));
        return fixture;
    }

    private static Stream<Arguments> validTransitions() {
        List<Arguments> args = new ArrayList<>();
        for (Map.Entry<GoalItemDeliveryStatus, Set<GoalItemDeliveryStatus>> entry : validFixture().entrySet()) {
            for (GoalItemDeliveryStatus target : entry.getValue()) {
                args.add(Arguments.of(entry.getKey(), target));
            }
        }
        return args.stream();
    }

    private static Stream<Arguments> invalidTransitions() {
        Map<GoalItemDeliveryStatus, Set<GoalItemDeliveryStatus>> fixture = validFixture();
        List<Arguments> args = new ArrayList<>();
        for (GoalItemDeliveryStatus from : GoalItemDeliveryStatus.values()) {
            for (GoalItemDeliveryStatus target : GoalItemDeliveryStatus.values()) {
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
            GoalItemDeliveryStatus from,
            GoalItemDeliveryStatus target) {
        assertTrue(from.canTransitionTo(target));
    }

    @ParameterizedTest(name = "{0} -> {1} is an invalid transition")
    @MethodSource("invalidTransitions")
    @DisplayName("canTransitionTo returns false for every non-canonical pair, including self-transitions")
    void canTransitionTo_shouldReturnFalse_whenPairIsNotCanonicalValid(
            GoalItemDeliveryStatus from,
            GoalItemDeliveryStatus target) {
        assertFalse(from.canTransitionTo(target));
    }

    @Test
    @DisplayName("canTransitionTo returns false when target is null")
    void canTransitionTo_shouldReturnFalse_whenTargetIsNull() {
        for (GoalItemDeliveryStatus status : GoalItemDeliveryStatus.values()) {
            assertFalse(status.canTransitionTo(null));
        }
    }

    @Test
    @DisplayName("GoalItemDeliveryStatus exposes exactly 5 constants")
    void shouldExposeFiveConstants() {
        assertEquals(5, GoalItemDeliveryStatus.values().length);
    }

    @Test
    @DisplayName("Exactly 4 ordered pairs are valid and 21 are invalid")
    void shouldHaveFourValidAndTwentyOneInvalidPairs() {
        assertEquals(4, validTransitions().count());
        assertEquals(21, invalidTransitions().count());
    }

    @Test
    @DisplayName("isTerminal returns true for terminal states (NOT_APPLICABLE, ITEM_CREDITED)")
    void isTerminal_shouldReturnTrue_forTerminalStates() {
        assertTrue(GoalItemDeliveryStatus.NOT_APPLICABLE.isTerminal());
        assertTrue(GoalItemDeliveryStatus.ITEM_CREDITED.isTerminal());
    }

    @Test
    @DisplayName("isTerminal returns false for non-terminal states (PENDING, ITEM_REQUESTED, ITEM_FAILED)")
    void isTerminal_shouldReturnFalse_forNonTerminalStates() {
        assertFalse(GoalItemDeliveryStatus.PENDING.isTerminal());
        assertFalse(GoalItemDeliveryStatus.ITEM_REQUESTED.isTerminal());
        assertFalse(GoalItemDeliveryStatus.ITEM_FAILED.isTerminal());
    }
}
