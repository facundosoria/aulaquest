package ar.edu.utn.frc.tup.p4.exceptions;

import ar.edu.utn.frc.tup.p4.models.enums.GoalStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IllegalGoalStateTransitionExceptionTest {

    @Test
    @DisplayName("Constructor stores current and target states and formats message in Spanish")
    void constructor_shouldStoreStatesAndFormatMessage() {
        IllegalGoalStateTransitionException ex = new IllegalGoalStateTransitionException(
                GoalStatus.DRAFT, GoalStatus.FUNDED);

        assertEquals(GoalStatus.DRAFT, ex.getCurrent());
        assertEquals(GoalStatus.FUNDED, ex.getTarget());
        assertTrue(ex.getMessage().contains("DRAFT"));
        assertTrue(ex.getMessage().contains("FUNDED"));
    }

    @Test
    @DisplayName("Constructor handles null current and target states gracefully")
    void constructor_shouldHandleNullStates() {
        IllegalGoalStateTransitionException ex = new IllegalGoalStateTransitionException(null, null);

        assertNull(ex.getCurrent());
        assertNull(ex.getTarget());
        assertTrue(ex.getMessage().contains("null"));
    }

    @Test
    @DisplayName("Constructor with null target formats clear discard error message")
    void constructor_shouldFormatClearDiscardMessageWhenTargetIsNull() {
        IllegalGoalStateTransitionException ex = new IllegalGoalStateTransitionException(
                GoalStatus.OPEN, null);

        assertEquals(GoalStatus.OPEN, ex.getCurrent());
        assertNull(ex.getTarget());
        assertTrue(ex.getMessage().contains("OPEN"));
        assertTrue(ex.getMessage().contains("DRAFT"));
    }
}
