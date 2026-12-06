package ar.edu.utn.frc.tup.p4.services.courseCohort;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CohortEnrollmentRulesTest {

    @Test
    void readsTheRulesStoredInTheSettings() {
        CohortEnrollmentRules rules = CohortEnrollmentRules.from(Map.of(
                CohortEnrollmentRules.ENROLLMENT_START_DATE_KEY, "2026-03-01",
                CohortEnrollmentRules.ENROLLMENT_DEADLINE_KEY, "2026-03-15",
                CohortEnrollmentRules.MAX_STUDENTS_KEY, 30));

        assertEquals(LocalDate.of(2026, 3, 1), rules.enrollmentStartDate());
        assertEquals(LocalDate.of(2026, 3, 15), rules.enrollmentDeadline());
        assertEquals(30, rules.maxStudents());
    }

    @Test
    void readsLegacyRowsStoredWithSnakeCaseKeys() {
        CohortEnrollmentRules rules = CohortEnrollmentRules.from(Map.of(
                "enrollment_deadline", "2026-03-15", "max_students", 30));

        assertEquals(LocalDate.of(2026, 3, 15), rules.enrollmentDeadline());
        assertEquals(30, rules.maxStudents());
    }

    @Test
    void ignoresMissingOrMalformedValues() {
        CohortEnrollmentRules empty = CohortEnrollmentRules.from(null);
        CohortEnrollmentRules malformed = CohortEnrollmentRules.from(Map.of(
                CohortEnrollmentRules.ENROLLMENT_START_DATE_KEY, "not a date",
                CohortEnrollmentRules.ENROLLMENT_DEADLINE_KEY, 20_260_315,
                CohortEnrollmentRules.MAX_STUDENTS_KEY, "30"));

        assertNull(empty.maxStudents());
        assertNull(malformed.enrollmentStartDate());
        assertNull(malformed.enrollmentDeadline());
        assertNull(malformed.maxStudents());
    }

    @Test
    void isOpenOnlyInsideThePeriodBounds() {
        CohortEnrollmentRules rules = new CohortEnrollmentRules(
                LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 15), null);

        assertFalse(rules.isOpenOn(LocalDate.of(2026, 2, 28)));
        assertTrue(rules.isOpenOn(LocalDate.of(2026, 3, 1)));
        assertTrue(rules.isOpenOn(LocalDate.of(2026, 3, 15)));
        assertFalse(rules.isOpenOn(LocalDate.of(2026, 3, 16)));
        assertTrue(new CohortEnrollmentRules(null, null, null).isOpenOn(LocalDate.of(2026, 3, 16)));
    }

    @Test
    void isFullOnlyWhenTheMaximumIsReached() {
        CohortEnrollmentRules rules = new CohortEnrollmentRules(null, null, 2);

        assertFalse(rules.isFull(1));
        assertTrue(rules.isFull(2));
        assertFalse(new CohortEnrollmentRules(null, null, null).isFull(500));
    }
}
