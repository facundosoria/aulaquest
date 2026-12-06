package ar.edu.utn.frc.tup.p4.reporting.entities;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("unit")
@DisplayName("CohortAcademicOutcome")
class CohortAcademicOutcomeTest {

    private static CohortAcademicOutcome outcome(Map<String, Integer> counts) {
        return new CohortAcademicOutcome("C-1", UUID.randomUUID(), 31, counts);
    }

    @Test
    @DisplayName("countOf - adds up the enrollments of every code asked for")
    void countOf_severalCodes_addsThemUp() {
        CohortAcademicOutcome cohort = outcome(Map.of("PROMOTED", 20, "REGULAR", 8, "DROPPED_OUT", 1));

        assertEquals(28, cohort.countOf(List.of("PROMOTED", "REGULAR")));
        assertEquals(1, cohort.countOf(Set.of("DROPPED_OUT")));
    }

    @Test
    @DisplayName("countOf - a code without an entry counts zero, as Courses leaves out the statuses nobody has")
    void countOf_absentCode_countsZero() {
        CohortAcademicOutcome cohort = outcome(Map.of("PROMOTED", 20));

        assertEquals(0, cohort.countOf(List.of("DROPPED_OUT")));
        assertEquals(0, cohort.countOf(List.of()));
    }

    @Test
    @DisplayName("a new entity starts with no counts instead of null")
    void newEntity_hasAnEmptyMap() {
        assertTrue(new CohortAcademicOutcome().getStatusCounts().isEmpty());
    }
}
