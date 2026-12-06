package ar.edu.utn.frc.tup.p4.models.enums;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class GoalBenefitTypeTest {

    @Test
    @DisplayName("GoalBenefitType exposes exactly 2 constants (ITEM, EXTERNAL)")
    void shouldExposeTwoConstants() {
        assertEquals(2, GoalBenefitType.values().length);
        assertNotNull(GoalBenefitType.valueOf("ITEM"));
        assertNotNull(GoalBenefitType.valueOf("EXTERNAL"));
    }
}
