package ar.edu.utn.frc.tup.p4.assessment.contract;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** CON-204 size bounds and their defaults. */
class AssessmentLimitsTest {

    @Test
    void exposesTheCon204Defaults() {
        AssessmentLimits defaults = AssessmentLimits.defaults();

        assertEquals(500, defaults.maxEvents());
        assertEquals(262_144L, defaults.maxEventBytes());
    }

    @Test
    void acceptsPositiveBounds() {
        AssessmentLimits limits = new AssessmentLimits(1, 1L);

        assertEquals(1, limits.maxEvents());
        assertEquals(1L, limits.maxEventBytes());
    }

    @Test
    void rejectsANonPositiveEventCount() {
        assertThrows(IllegalArgumentException.class, () -> new AssessmentLimits(0, 1L));
    }

    @Test
    void rejectsANonPositiveByteBound() {
        assertThrows(IllegalArgumentException.class, () -> new AssessmentLimits(1, 0L));
    }
}
