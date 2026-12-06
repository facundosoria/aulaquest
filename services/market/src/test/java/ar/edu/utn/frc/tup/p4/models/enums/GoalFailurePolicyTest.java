package ar.edu.utn.frc.tup.p4.models.enums;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;

class GoalFailurePolicyTest {

    @Test
    @DisplayName("GoalFailurePolicy exposes exactly 2 constants (REFUND, FORFEIT)")
    void shouldExposeTwoConstants() {
        assertEquals(2, GoalFailurePolicy.values().length);
        assertNotNull(GoalFailurePolicy.valueOf("REFUND"));
        assertNotNull(GoalFailurePolicy.valueOf("FORFEIT"));
    }

    @Test
    @DisplayName("DEFAULT constant is REFUND")
    void shouldExposeRefundAsDefaultPolicy() {
        assertSame(GoalFailurePolicy.REFUND, GoalFailurePolicy.DEFAULT);
    }
}
