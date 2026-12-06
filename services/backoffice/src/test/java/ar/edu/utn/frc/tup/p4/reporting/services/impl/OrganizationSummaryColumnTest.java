package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.reporting.dtos.export.CourseSummaryItemDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.OrganizationSummaryFiltersDto;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("unit")
@DisplayName("OrganizationSummaryColumn")
class OrganizationSummaryColumnTest {

    private static final LocalDate FROM = LocalDate.of(2026, 10, 8);
    private static final LocalDate TO = LocalDate.of(2026, 11, 7);

    @Test
    @DisplayName("a round trip keeps the period and the courses")
    void toColumn_roundTrip_keepsPeriodAndCourses() {
        // GIVEN
        final OrganizationSummaryFiltersDto original = filters(List.of(
                CourseSummaryItemDto.builder().id("a").name("Bases de Datos").cohort(null).status("ARCHIVED")
                        .startDate(LocalDate.of(2026, 10, 9)).endDate(null).build()));

        // WHEN
        final OrganizationSummaryFiltersDto restored =
                OrganizationSummaryColumn.fromColumn(OrganizationSummaryColumn.toColumn(original));

        // THEN
        assertEquals(FROM, restored.getFrom());
        assertEquals(TO, restored.getTo());
        assertEquals(1, restored.getCourses().size());
        assertEquals("a", restored.getCourses().get(0).getId());
        assertEquals("Bases de Datos", restored.getCourses().get(0).getName());
        assertEquals("ARCHIVED", restored.getCourses().get(0).getStatus());
        assertEquals(LocalDate.of(2026, 10, 9), restored.getCourses().get(0).getStartDate());
        assertNull(restored.getCourses().get(0).getCohort());
        assertNull(restored.getCourses().get(0).getEndDate());
    }

    @Test
    @DisplayName("toColumn leaves out the absent course fields")
    void toColumn_absentFields_areNotStored() {
        // GIVEN
        final OrganizationSummaryFiltersDto filters = filters(List.of(
                CourseSummaryItemDto.builder().id("a").name("Curso").build()));

        // WHEN
        final Map<String, Object> column = OrganizationSummaryColumn.toColumn(filters);

        // THEN
        final Map<?, ?> item = (Map<?, ?>) ((List<?>) column.get("courses")).get(0);
        assertEquals(Map.of("id", "a", "name", "Curso"), item);
        assertFalse(item.containsKey("cohort"));
    }

    @Test
    @DisplayName("toColumn stores an empty course list when there are no courses")
    void toColumn_nullCourses_storesEmptyList() {
        // GIVEN
        final OrganizationSummaryFiltersDto filters = filters(null);

        // WHEN
        final Map<String, Object> column = OrganizationSummaryColumn.toColumn(filters);

        // THEN
        assertEquals(List.of(), column.get("courses"));
        assertEquals(List.of(), OrganizationSummaryColumn.fromColumn(column).getCourses());
    }

    @Test
    @DisplayName("fromColumn skips stored items that are not courses")
    void fromColumn_nonMapItems_areSkipped() {
        // GIVEN
        final Map<String, Object> column = Map.of("from", FROM.toString(), "to", TO.toString(),
                "courses", List.of("not a course", Map.of("id", "b", "name", "Curso", "start_date", "")));

        // WHEN
        final OrganizationSummaryFiltersDto restored = OrganizationSummaryColumn.fromColumn(column);

        // THEN
        assertEquals(1, restored.getCourses().size());
        assertEquals("b", restored.getCourses().get(0).getId());
        assertNull(restored.getCourses().get(0).getStartDate());
    }

    @Test
    @DisplayName("fromColumn refuses a column that does not hold a summary")
    void fromColumn_notAMap_throwsIllegalState() {
        // GIVEN / WHEN
        final IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> OrganizationSummaryColumn.fromColumn("not a map"));

        // THEN
        assertEquals("organization summary job has no filters", ex.getMessage());
    }

    @Test
    @DisplayName("a round trip preserves enriched operational fields alongside legacy keys")
    void toColumn_roundTrip_preservesEnrichedOperationalFields() {
        // GIVEN
        final OrganizationSummaryFiltersDto original = filters(List.of(
                CourseSummaryItemDto.builder()
                        .id("c1")
                        .name("Comision A")
                        .subjectName("Programacion IV")
                        .cohortLabel("2W2")
                        .status("ACTIVE")
                        .startDate(LocalDate.of(2026, 8, 1))
                        .endDate(LocalDate.of(2026, 12, 1))
                        .modality("VIRTUAL")
                        .visibility("INVITE_ONLY")
                        .enrollmentStartDate(LocalDate.of(2026, 7, 1))
                        .enrollmentDeadline(LocalDate.of(2026, 7, 25))
                        .maxStudents(60)
                        .enrolledStudents(0)
                        .aiEnabled(Boolean.TRUE)
                        .authoringEnabled(Boolean.TRUE)
                        .calibrationStatus("APPROVED")
                        .gitOrganization("utn-p4-2w2")
                        .build()));

        // WHEN
        final OrganizationSummaryFiltersDto restored =
                OrganizationSummaryColumn.fromColumn(OrganizationSummaryColumn.toColumn(original));

        // THEN
        final CourseSummaryItemDto item = restored.getCourses().get(0);
        assertEquals("Programacion IV", item.getSubjectName());
        assertEquals("2W2", item.getCohortLabel());
        assertEquals("VIRTUAL", item.getModality());
        assertEquals("INVITE_ONLY", item.getVisibility());
        assertEquals(LocalDate.of(2026, 7, 1), item.getEnrollmentStartDate());
        assertEquals(LocalDate.of(2026, 7, 25), item.getEnrollmentDeadline());
        assertEquals(60, item.getMaxStudents());
        assertEquals(0, item.getEnrolledStudents());
        assertEquals(Boolean.TRUE, item.getAiEnabled());
        assertEquals(Boolean.TRUE, item.getAuthoringEnabled());
        assertEquals("APPROVED", item.getCalibrationStatus());
        assertEquals("utn-p4-2w2", item.getGitOrganization());
    }

    @Test
    @DisplayName("fromColumn reads legacy six-field maps without requiring operational attributes")
    void fromColumn_legacySixFieldMap_readsGracefully() {
        // GIVEN
        final Map<String, Object> legacy = Map.of(
                "from", FROM.toString(),
                "to", TO.toString(),
                "courses", List.of(Map.of(
                        "id", "legacy-1",
                        "name", "Base de Datos",
                        "cohort", "2026-A",
                        "status", "DRAFT",
                        "start_date", "2026-08-01",
                        "end_date", "2026-12-01")));

        // WHEN
        final CourseSummaryItemDto item = OrganizationSummaryColumn.fromColumn(legacy).getCourses().get(0);

        // THEN
        assertEquals("legacy-1", item.getId());
        assertEquals("Base de Datos", item.getName());
        assertEquals("2026-A", item.getCohort());
        assertEquals("DRAFT", item.getStatus());
        assertNull(item.getSubjectName());
        assertNull(item.getMaxStudents());
        assertNull(item.getAiEnabled());
    }

    @Test
    @DisplayName("fromColumn degrades malformed integer and date strings to null instead of throwing")
    void fromColumn_malformedIntegerAndDateStrings_returnsNullFields() {
        // GIVEN
        final Map<String, Object> malformed = Map.of(
                "from", FROM.toString(),
                "to", TO.toString(),
                "courses", List.of(Map.of(
                        "id", "bad-1",
                        "name", "Algoritmos",
                        "max_students", "not-an-int",
                        "enrolled_students", "12.5",
                        "start_date", "not-a-date",
                        "enrollment_deadline", "99/99")));

        // WHEN
        final CourseSummaryItemDto item = OrganizationSummaryColumn.fromColumn(malformed).getCourses().get(0);

        // THEN
        assertNull(item.getMaxStudents());
        assertNull(item.getEnrolledStudents());
        assertNull(item.getStartDate());
        assertNull(item.getEnrollmentDeadline());
    }

    @Test
    @DisplayName("CourseSummaryItemDto rejects out-of-range optional fields and ignores client enrolled_students")
    void courseSummaryItemDto_validationAndReadOnlyEnrolledStudents_enforced() throws Exception {
        // GIVEN
        final ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());
        final String payload = """
                {
                  "id": "c-1",
                  "name": "Programación IV",
                  "max_students": 100001,
                  "enrolled_students": 999,
                  "git_organization": "%s"
                }
                """.formatted("g".repeat(101));
        final CourseSummaryItemDto dto = mapper.readValue(payload, CourseSummaryItemDto.class);
        final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

        // WHEN
        final Set<ConstraintViolation<CourseSummaryItemDto>> violations = validator.validate(dto);

        // THEN
        assertNull(dto.getEnrolledStudents());
        assertEquals(2, violations.size());
        assertTrue(violations.stream().anyMatch(v -> v.getPropertyPath().toString().equals("maxStudents")));
        assertTrue(violations.stream().anyMatch(v -> v.getPropertyPath().toString().equals("gitOrganization")));
    }

    private static OrganizationSummaryFiltersDto filters(final List<CourseSummaryItemDto> courses) {
        return OrganizationSummaryFiltersDto.builder().from(FROM).to(TO).courses(courses).build();
    }
}
