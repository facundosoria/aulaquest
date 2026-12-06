package ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

@Tag("unit")
class ReportDimensionTest {

    @Test
    @DisplayName("values - never exposes a teacher dimension (no teacher comparison, D-06)")
    void values_allDimensions_neverContainTeacher() {
        // GIVEN
        List<String> names = Arrays.stream(ReportDimension.values())
                .map(Enum::name)
                .toList();

        // WHEN
        boolean hasTeacher = names.contains("TEACHER");

        // THEN
        assertFalse(hasTeacher);
    }

    @Test
    @DisplayName("values - never exposes a per-student dimension")
    void values_allDimensions_neverContainStudent() {
        // GIVEN
        List<String> names = Arrays.stream(ReportDimension.values())
                .map(Enum::name)
                .toList();

        // WHEN
        boolean hasStudent = names.contains("STUDENT");

        // THEN
        assertFalse(hasStudent);
    }

    @Test
    @DisplayName("values - exposes exactly the allowed dimensions of the contract")
    void values_allDimensions_matchTheAllowedList() {
        // GIVEN
        Set<String> expected = Set.of("WEEK", "CHALLENGE", "RISK_LEVEL", "COURSE");

        // WHEN
        Set<String> actual = Arrays.stream(ReportDimension.values())
                .map(Enum::name)
                .collect(Collectors.toSet());

        // THEN
        assertEquals(expected, actual);
    }
}
