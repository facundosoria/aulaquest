package ar.edu.utn.frc.tup.p4.entities;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CourseCohortAuthoringEnabledTest {

    @Test
    void emptyConstructorStartsWithAuthoringDisabled() {
        assertFalse(new CourseCohort().isAuthoringEnabled());
    }

    @Test
    void creationConstructorStartsWithAuthoringDisabled() {
        CourseCohort cohort = new CourseCohort(
                null, LocalDate.of(2026, 4, 1), LocalDate.of(2026, 7, 31));

        assertFalse(cohort.isAuthoringEnabled());
    }

    @Test
    void builderStartsWithAuthoringDisabled() {
        assertFalse(CourseCohort.builder().build().isAuthoringEnabled());
    }

    @Test
    void setterChangesOnlyTheAuthoringPreference() {
        CourseCohort cohort = new CourseCohort();
        cohort.setAuthoringEnabled(true);

        assertTrue(cohort.isAuthoringEnabled());
        assertFalse(cohort.isAiEnabled());

        cohort.setAuthoringEnabled(false);

        assertFalse(cohort.isAuthoringEnabled());
    }
}
