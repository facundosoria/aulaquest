package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("unit")
@DisplayName("Unit tests for NoOpExportNameResolver")
class NoOpExportNameResolverTest {

    private final NoOpExportNameResolver resolver = new NoOpExportNameResolver();

    @Test
    @DisplayName("studentNames knows no student")
    void studentNames_anyStudents_returnsNoNames() {
        // GIVEN / WHEN
        Map<String, String> names = resolver.studentNames(List.of("std-1", "std-2"), UUID.randomUUID());

        // THEN
        assertTrue(names.isEmpty());
    }

    @Test
    @DisplayName("studentNames with no students returns no names")
    void studentNames_noStudents_returnsNoNames() {
        // GIVEN / WHEN
        Map<String, String> names = resolver.studentNames(List.of(), null);

        // THEN
        assertTrue(names.isEmpty());
    }

    @Test
    @DisplayName("courseName knows no course")
    void courseName_anyCourse_returnsEmpty() {
        // GIVEN / WHEN
        Optional<String> name = resolver.courseName("C-1");
        Optional<String> scoped = resolver.courseName("C-1", UUID.randomUUID());

        // THEN
        assertEquals(Optional.empty(), name);
        assertEquals(Optional.empty(), scoped);
    }

    @Test
    @DisplayName("courseNames knows no course")
    void courseNames_anyCourses_returnsNoNames() {
        // GIVEN / WHEN
        Map<String, String> names = resolver.courseNames(List.of("C-1", "C-2"));

        // THEN
        assertTrue(names.isEmpty());
    }
}
