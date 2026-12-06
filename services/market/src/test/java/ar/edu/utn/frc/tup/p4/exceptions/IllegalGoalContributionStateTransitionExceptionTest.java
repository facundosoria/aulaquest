package ar.edu.utn.frc.tup.p4.exceptions;

import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.GoalItemDeliveryStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

@DisplayName("IllegalGoalContributionStateTransitionException unit tests")
class IllegalGoalContributionStateTransitionExceptionTest {

    @Test
    @DisplayName("Contribution status constructor stores current and target and formats message")
    void contributionStatusConstructorStoresStatesAndFormatsMessage() {
        IllegalGoalContributionStateTransitionException ex =
                new IllegalGoalContributionStateTransitionException(
                        GoalContributionStatus.CHARGED,
                        GoalContributionStatus.HELD);

        assertSame(GoalContributionStatus.CHARGED, ex.getCurrent());
        assertSame(GoalContributionStatus.HELD, ex.getTarget());
        assertNull(ex.getCurrentItemStatus());
        assertNull(ex.getTargetItemStatus());
        assertEquals("Transición de estado de aporte inválida: CHARGED -> HELD", ex.getMessage());
    }

    @Test
    @DisplayName("Contribution status constructor handles null current or target")
    void contributionStatusConstructorHandlesNulls() {
        IllegalGoalContributionStateTransitionException ex =
                new IllegalGoalContributionStateTransitionException(
                        GoalContributionStatus.HELD,
                        null);

        assertSame(GoalContributionStatus.HELD, ex.getCurrent());
        assertNull(ex.getTarget());
        assertNull(ex.getCurrentItemStatus());
        assertNull(ex.getTargetItemStatus());
        assertEquals("Transición de estado de aporte inválida: HELD -> null", ex.getMessage());
    }

    @Test
    @DisplayName("Item delivery status constructor stores currentItemStatus and targetItemStatus and formats message")
    void itemDeliveryStatusConstructorStoresStatesAndFormatsMessage() {
        IllegalGoalContributionStateTransitionException ex =
                new IllegalGoalContributionStateTransitionException(
                        GoalItemDeliveryStatus.NOT_APPLICABLE,
                        GoalItemDeliveryStatus.ITEM_REQUESTED);

        assertNull(ex.getCurrent());
        assertNull(ex.getTarget());
        assertSame(GoalItemDeliveryStatus.NOT_APPLICABLE, ex.getCurrentItemStatus());
        assertSame(GoalItemDeliveryStatus.ITEM_REQUESTED, ex.getTargetItemStatus());
        assertEquals(
                "Transición de estado de entrega de ítem inválida: NOT_APPLICABLE -> ITEM_REQUESTED",
                ex.getMessage());
    }

    @Test
    @DisplayName("Item delivery status constructor handles null current or target")
    void itemDeliveryStatusConstructorHandlesNulls() {
        IllegalGoalContributionStateTransitionException ex =
                new IllegalGoalContributionStateTransitionException(
                        GoalItemDeliveryStatus.PENDING,
                        null);

        assertNull(ex.getCurrent());
        assertNull(ex.getTarget());
        assertSame(GoalItemDeliveryStatus.PENDING, ex.getCurrentItemStatus());
        assertNull(ex.getTargetItemStatus());
        assertEquals(
                "Transición de estado de entrega de ítem inválida: PENDING -> null",
                ex.getMessage());
    }
}
