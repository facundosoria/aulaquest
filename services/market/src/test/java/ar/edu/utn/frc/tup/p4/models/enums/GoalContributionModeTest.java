package ar.edu.utn.frc.tup.p4.models.enums;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class GoalContributionModeTest {

    @Test
    @DisplayName("GoalContributionMode exposes exactly 2 constants (FREE, FIXED)")
    void shouldExposeTwoConstants() {
        assertEquals(2, GoalContributionMode.values().length);
        assertNotNull(GoalContributionMode.valueOf("FREE"));
        assertNotNull(GoalContributionMode.valueOf("FIXED"));
    }
}
