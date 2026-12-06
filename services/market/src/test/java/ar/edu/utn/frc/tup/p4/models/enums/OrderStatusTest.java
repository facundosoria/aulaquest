package ar.edu.utn.frc.tup.p4.models.enums;

import org.junit.jupiter.api.DisplayName;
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

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OrderStatusTest {

    /**
     * Hand-listed fixture of the 9 canonical valid transitions (proposal.md D4,
     * design.md "OrderStatus diff"). Independent from {@code OrderStatus}'s own
     * transition table on purpose: deriving the expected set from production
     * would make the invalid-pair test tautological.
     */
    private static Map<OrderStatus, Set<OrderStatus>> validFixture() {
        Map<OrderStatus, Set<OrderStatus>> fixture = new EnumMap<>(OrderStatus.class);
        fixture.put(OrderStatus.CREATED, EnumSet.of(OrderStatus.HOLD_REQUESTED, OrderStatus.CANCELLED, OrderStatus.REJECTED));
        fixture.put(OrderStatus.HOLD_REQUESTED, EnumSet.of(
                OrderStatus.HOLD_GRANTED,
                OrderStatus.REJECTED_INSUFFICIENT_FUNDS,
                OrderStatus.REJECTED,
                OrderStatus.EXPIRED,
                OrderStatus.CANCELLED));
        fixture.put(OrderStatus.HOLD_GRANTED, EnumSet.of(
                OrderStatus.ITEM_PROVISION_REQUESTED, OrderStatus.EXPIRED, OrderStatus.CANCELLED));
        fixture.put(OrderStatus.ITEM_PROVISION_REQUESTED, EnumSet.of(
                OrderStatus.ITEM_PROVISIONED, OrderStatus.CANCELLED));
        // US-138 T05 (D6): new edge, used only when the post-retry Banco status
        // query reports RELEASED or EXPIRED after the item was already delivered.
        fixture.put(OrderStatus.ITEM_PROVISIONED, EnumSet.of(OrderStatus.CONFIRMED, OrderStatus.CANCELLED));
        fixture.put(OrderStatus.CONFIRMED, EnumSet.noneOf(OrderStatus.class));
        fixture.put(OrderStatus.REJECTED_INSUFFICIENT_FUNDS, EnumSet.noneOf(OrderStatus.class));
        fixture.put(OrderStatus.REJECTED, EnumSet.noneOf(OrderStatus.class));
        fixture.put(OrderStatus.CANCELLED, EnumSet.noneOf(OrderStatus.class));
        fixture.put(OrderStatus.EXPIRED, EnumSet.noneOf(OrderStatus.class));
        fixture.put(OrderStatus.PROCESSING, EnumSet.noneOf(OrderStatus.class));
        return fixture;
    }

    private static Stream<Arguments> validTransitions() {
        List<Arguments> args = new ArrayList<>();
        for (Map.Entry<OrderStatus, Set<OrderStatus>> entry : validFixture().entrySet()) {
            for (OrderStatus target : entry.getValue()) {
                args.add(Arguments.of(entry.getKey(), target));
            }
        }
        return args.stream();
    }

    private static Stream<Arguments> invalidTransitions() {
        Map<OrderStatus, Set<OrderStatus>> fixture = validFixture();
        List<Arguments> args = new ArrayList<>();
        for (OrderStatus from : OrderStatus.values()) {
            for (OrderStatus target : OrderStatus.values()) {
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
    void canTransitionTo_shouldReturnTrue_whenPairIsCanonicalValid(OrderStatus from, OrderStatus target) {
        assertTrue(from.canTransitionTo(target));
    }

    @ParameterizedTest(name = "{0} -> {1} is an invalid transition")
    @MethodSource("invalidTransitions")
    @DisplayName("canTransitionTo returns false for every non-canonical pair, including self-transitions")
    void canTransitionTo_shouldReturnFalse_whenPairIsNotCanonicalValid(OrderStatus from, OrderStatus target) {
        assertFalse(from.canTransitionTo(target));
    }

    @org.junit.jupiter.api.Test
    @DisplayName("OrderStatus exposes exactly 11 constants after adding REJECTED (US-5193 T07)")
    void shouldExposeElevenConstants() {
        org.junit.jupiter.api.Assertions.assertEquals(11, OrderStatus.values().length);
    }

    @org.junit.jupiter.api.Test
    @DisplayName("Exactly 15 ordered pairs remain valid and 106 are invalid, including every PROCESSING pair")
    void shouldHaveFourteenValidAndOneHundredSevenInvalidPairs() {
        org.junit.jupiter.api.Assertions.assertEquals(15, validTransitions().count());
        org.junit.jupiter.api.Assertions.assertEquals(106, invalidTransitions().count());
    }

    @org.junit.jupiter.api.Test
    @DisplayName("CREATED to REJECTED is a valid transition when AI credits reservation is rejected (B8 T4/T5)")
    void canTransitionTo_shouldReturnTrue_forCreatedToRejected() {
        assertTrue(OrderStatus.CREATED.canTransitionTo(OrderStatus.REJECTED));
    }

    @org.junit.jupiter.api.Test
    @DisplayName("ITEM_PROVISIONED to CANCELLED is a valid transition (US-138 T05, D6 new edge)")
    void canTransitionTo_shouldReturnTrue_forNewEdgeItemProvisionedToCancelled() {
        assertTrue(OrderStatus.ITEM_PROVISIONED.canTransitionTo(OrderStatus.CANCELLED));
    }

    @org.junit.jupiter.api.Test
    @DisplayName("PROCESSING has zero incoming and zero outgoing edges (D1)")
    void processing_shouldHaveNoIncomingOrOutgoingEdges() {
        assertFalse(OrderStatus.PROCESSING.canTransitionTo(OrderStatus.PROCESSING));
        for (OrderStatus state : OrderStatus.values()) {
            assertFalse(OrderStatus.PROCESSING.canTransitionTo(state));
            assertFalse(state.canTransitionTo(OrderStatus.PROCESSING));
        }
    }

    @org.junit.jupiter.api.Test
    @DisplayName("The removed direct edge HOLD_GRANTED -> CONFIRMED is rejected (D4)")
    void canTransitionTo_shouldReturnFalse_forRemovedEdgeHoldGrantedToConfirmed() {
        assertFalse(OrderStatus.HOLD_GRANTED.canTransitionTo(OrderStatus.CONFIRMED));
    }

    @org.junit.jupiter.api.Test
    @DisplayName("HOLD_GRANTED to CANCELLED is a valid transition when cancelled by student (US-9733 T03)")
    void canTransitionTo_shouldReturnTrue_forHoldGrantedToCancelled() {
        assertTrue(OrderStatus.HOLD_GRANTED.canTransitionTo(OrderStatus.CANCELLED));
    }

    @org.junit.jupiter.api.Test
    @DisplayName("CREATED and HOLD_REQUESTED to CANCELLED are valid transitions (US-9733 T03)")
    void canTransitionTo_shouldReturnTrue_forCreatedAndHoldRequestedToCancelled() {
        assertTrue(OrderStatus.CREATED.canTransitionTo(OrderStatus.CANCELLED));
        assertTrue(OrderStatus.HOLD_REQUESTED.canTransitionTo(OrderStatus.CANCELLED));
    }
}
