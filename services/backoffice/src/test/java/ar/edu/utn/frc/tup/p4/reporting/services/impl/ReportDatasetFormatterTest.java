package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.administration.services.AuditHistoryFilter;
import ar.edu.utn.frc.tup.p4.reporting.dtos.StudentActivitySummaryDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportConfigDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportTable;
import ar.edu.utn.frc.tup.p4.reporting.entities.ExportType;
import ar.edu.utn.frc.tup.p4.reporting.entities.RiskLevel;
import ar.edu.utn.frc.tup.p4.reporting.services.CohortSummaryQuery;
import ar.edu.utn.frc.tup.p4.reporting.services.ExportNameResolver;
import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportScope;
import ar.edu.utn.frc.tup.p4.reporting.services.dynamic.engine.ReportEngineProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@Tag("unit")
@ExtendWith(MockitoExtension.class)
@DisplayName("Unit tests for ReportDatasetFormatter")
class ReportDatasetFormatterTest {

    /** Readable columns of the cohort summary and the teacher panel exports. */
    private static final List<String> STUDENT_HEADERS = List.of("Alumno", "Curso", "Intentos", "Intentos aprobados",
            "Intentos desaprobados", "Desafíos aprobados", "Desafíos desaprobados", "Vidas agotadas",
            "Nivel de riesgo", "Última actividad");

    /** Instant the exports of these tests are generated at: 09:00 in Cordoba. */
    private static final OffsetDateTime GENERATED_AT = OffsetDateTime.of(2026, 10, 8, 12, 0, 0, 0, ZoneOffset.UTC);

    /** Identifier of a student, as T01 gives it. */
    private static final String STUDENT_UUID = "3f2b8c1e-9d4a-4e6b-8a7c-1b2d3e4f5a6b";

    /** Identifier of a course, as T02 gives it. */
    private static final String COURSE_UUID = "a1b2c3d4-e5f6-4a7b-8c9d-0e1f2a3b4c5d";

    /** What a cell holding an identifier looks like. */
    private static final Pattern UUID_PATTERN = Pattern.compile(
            "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}", Pattern.CASE_INSENSITIVE);

    @Mock
    private CohortSummaryQuery cohortSummaryQuery;

    @Mock
    private ExportNameResolver nameResolver;

    @Mock
    private ParameterAuditRows parameterAuditRows;

    @Mock
    private DynamicReportRows dynamicReportRows;

    private ReportEngineProperties engineProperties;

    private ReportDatasetFormatter formatter;

    @BeforeEach
    void setUp() {
        engineProperties = new ReportEngineProperties();
        formatter = new ReportDatasetFormatter(cohortSummaryQuery, engineProperties, nameResolver,
                parameterAuditRows,
                dynamicReportRows);
    }

    /** Checks the formatter forwards persisted audit ordering unchanged. */
    @Test
    @DisplayName("Audit filters and sort are delegated without changing the returned order")
    void getRows_auditSort_delegatesToAuditRows() {
        // GIVEN
        List<List<String>> expected = List.of(List.of("first"), List.of("second"));
        when(parameterAuditRows.build(AuditHistoryFilter.NONE, "actor_name,desc", TestOrganizations.ORGANIZATION_ID,
                ReportTexts.DEFAULT_LANGUAGE)).thenReturn(expected);
        // WHEN
        List<List<String>> result = formatter.getRows(ExportType.PARAMETERS_AUDIT, null, GENERATED_AT,
                AuditHistoryFilter.NONE, "actor_name,desc", TestOrganizations.ORGANIZATION_ID);
        // THEN
        assertSame(expected, result);
    }

    @Test
    @DisplayName("getHeaders for COHORT_SUMMARY returns the student columns")
    void getHeaders_cohortSummary_returnsStudentColumns() {
        // GIVEN / WHEN
        List<String> headers = formatter.getHeaders(ExportType.COHORT_SUMMARY);

        // THEN
        assertEquals(STUDENT_HEADERS, headers);
    }

    @Test
    @DisplayName("getHeaders for TEACHER_PANEL returns the student columns")
    void getHeaders_teacherPanel_returnsStudentColumns() {
        // GIVEN / WHEN
        List<String> headers = formatter.getHeaders(ExportType.TEACHER_PANEL);

        // THEN
        assertEquals(STUDENT_HEADERS, headers);
    }

    @Test
    @DisplayName("getHeaders for DYNAMIC_METRICS has no columns by type: they depend on the definition")
    void getHeaders_dynamicMetrics_returnsNoColumns() {
        // GIVEN / WHEN
        List<String> headers = formatter.getHeaders(ExportType.DYNAMIC_METRICS);

        // THEN
        assertEquals(List.of(), headers);
    }

    @Test
    @DisplayName("getHeaders for PARAMETERS_AUDIT returns the audit columns")
    void getHeaders_parametersAudit_returnsAuditColumns() {
        // GIVEN / WHEN
        List<String> headers = formatter.getHeaders(ExportType.PARAMETERS_AUDIT);

        // THEN
        assertEquals(ParameterAuditRows.HEADERS, headers);
    }

    @Test
    @DisplayName("getHeaders for AI_CONSUMPTION_METRICS is empty while the export is not available")
    void getHeaders_aiConsumptionMetrics_returnsNoColumns() {
        // GIVEN / WHEN
        List<String> headers = formatter.getHeaders(ExportType.AI_CONSUMPTION_METRICS);

        // THEN
        assertEquals(List.of(), headers);
    }

    @Test
    @DisplayName("getHeaders for STUDENTS_AT_RISK returns risk columns")
    void getHeaders_studentsAtRisk_returnsRiskColumns() {
        // GIVEN / WHEN
        List<String> headers = formatter.getHeaders(ExportType.STUDENTS_AT_RISK);

        // THEN
        assertEquals(10, headers.size());
        assertEquals("Alumno", headers.get(0));
        assertEquals("Nivel de riesgo", headers.get(2));
    }

    @Test
    @DisplayName("getRows for AI_CONSUMPTION_METRICS fails, so a stale job ends FAILED instead of a fake file")
    void getRows_aiConsumptionMetrics_throwsUnsupportedOperation() {
        // GIVEN / WHEN
        Executable action = () -> formatter.getRows(ExportType.AI_CONSUMPTION_METRICS, null, GENERATED_AT, AuditHistoryFilter.NONE, TestOrganizations.ORGANIZATION_ID);

        // THEN
        UnsupportedOperationException ex = assertThrows(UnsupportedOperationException.class, action);
        assertEquals("AI_CONSUMPTION_METRICS export is not available yet: AI consumption data from T07 is not integrated",
                ex.getMessage());
    }

    @Test
    @DisplayName("getRows for a cohort report without course returns no rows")
    void getRows_cohortSummaryWithoutCourse_returnsEmpty() {
        // GIVEN / WHEN
        List<List<String>> rows = formatter.getRows(ExportType.COHORT_SUMMARY, null, GENERATED_AT, AuditHistoryFilter.NONE, TestOrganizations.ORGANIZATION_ID);

        // THEN
        assertEquals(List.of(), rows);
    }

    @Test
    @DisplayName("getRows for a cohort report when the query answers null returns no rows")
    void getRows_cohortSummaryWithNullSummaries_returnsEmpty() {
        // GIVEN
        when(cohortSummaryQuery.getCohortSummary("C-1")).thenReturn(null);

        // WHEN
        List<List<String>> rows = formatter.getRows(ExportType.COHORT_SUMMARY, "C-1", GENERATED_AT, AuditHistoryFilter.NONE, TestOrganizations.ORGANIZATION_ID);

        // THEN
        assertEquals(List.of(), rows);
    }

    @Test
    @DisplayName("getRows for a cohort report maps every column and defaults the null fields")
    void getRows_cohortSummaryWithStudents_mapsEveryColumn() {
        // GIVEN
        OffsetDateTime lastActivityAt = OffsetDateTime.of(2026, 10, 8, 12, 0, 0, 0, ZoneOffset.UTC);
        StudentActivitySummaryDto full = StudentActivitySummaryDto.builder()
                .studentId("std-1")
                .courseId("C-1")
                .attempts(10)
                .passed(7)
                .failed(3)
                .challengesPassed(4)
                .challengesFailed(1)
                .livesExhausted(1)
                .riskLevel(RiskLevel.GREEN)
                .lastActivityAt(lastActivityAt)
                .build();
        StudentActivitySummaryDto empty = new StudentActivitySummaryDto();
        when(cohortSummaryQuery.getCohortSummary("C-1")).thenReturn(List.of(full, empty));

        // WHEN
        List<List<String>> rows = formatter.getRows(ExportType.TEACHER_PANEL, "C-1", GENERATED_AT, AuditHistoryFilter.NONE, TestOrganizations.ORGANIZATION_ID);

        // THEN
        assertEquals(2, rows.size());
        assertEquals(List.of("Alumno 1", "Curso sin nombre", "10", "7", "3", "4", "1", "1", "Riesgo bajo",
                "08/10/2026 09:00"), rows.get(0));
        assertEquals(List.of("Alumno 2", "Curso sin nombre", "0", "0", "0", "0", "0", "0", "", ""), rows.get(1));
    }

    @Test
    @DisplayName("getRows for a dynamic report is refused: its table is built from the definition")
    void getRows_dynamicMetrics_throwsUnsupported() {
        // GIVEN / WHEN
        Executable action = () -> formatter.getRows(ExportType.DYNAMIC_METRICS, "C-1", GENERATED_AT,
                AuditHistoryFilter.NONE, TestOrganizations.ORGANIZATION_ID);

        // THEN
        UnsupportedOperationException ex = assertThrows(UnsupportedOperationException.class, action);
        assertEquals(ReportDatasetFormatter.DYNAMIC_NEEDS_DEFINITION, ex.getMessage());
    }

    @Test
    @DisplayName("getRows for an organization summary is refused: its rows come from the job filters")
    void getRows_organizationSummary_throwsUnsupported() {
        // GIVEN / WHEN
        Executable action = () -> formatter.getRows(ExportType.ORGANIZATION_SUMMARY, "C-1", GENERATED_AT,
                AuditHistoryFilter.NONE, TestOrganizations.ORGANIZATION_ID);

        // THEN
        UnsupportedOperationException ex = assertThrows(UnsupportedOperationException.class, action);
        assertEquals("ORGANIZATION_SUMMARY rows come from the job filters, not from the reporting read model",
                ex.getMessage());
    }

    @Test
    @DisplayName("getDynamicTable hands the definition and the scope to the dynamic rows")
    void getDynamicTable_definition_delegatesToTheDynamicRows() {
        // GIVEN
        ReportConfigDto definition = ReportConfigDto.builder().courseId("C-1").build();
        ReportScope scope = ReportScope.forCourse("C-1", TestOrganizations.ORGANIZATION_ID);
        ExportTable table = ExportTable.of(List.of("Alumnos activos", "Período"), List.of(List.of("3", "x")));
        when(dynamicReportRows.build(definition, scope, 5)).thenReturn(table);

        // WHEN
        ExportTable result = formatter.getDynamicTable(definition, scope, 5);

        // THEN
        assertSame(table, result);
    }

    @Test
    @DisplayName("getHeaders with a null export type has no columns")
    void getHeaders_nullType_returnsNoColumns() {
        // GIVEN / WHEN
        List<String> headers = formatter.getHeaders(null);

        // THEN
        assertEquals(List.of(), headers);
    }

    @Test
    @DisplayName("getRows for a teacher panel without course returns no rows")
    void getRows_teacherPanelWithoutCourse_returnsEmpty() {
        // GIVEN / WHEN
        List<List<String>> rows = formatter.getRows(ExportType.TEACHER_PANEL, null, GENERATED_AT, AuditHistoryFilter.NONE, TestOrganizations.ORGANIZATION_ID);

        // THEN
        assertEquals(List.of(), rows);
    }

    @Test
    @DisplayName("getRows for a cohort report with an empty student list returns no rows")
    void getRows_cohortSummaryWithEmptyList_returnsEmpty() {
        // GIVEN
        when(cohortSummaryQuery.getCohortSummary("C-1")).thenReturn(List.of());

        // WHEN
        List<List<String>> rows = formatter.getRows(ExportType.COHORT_SUMMARY, "C-1", GENERATED_AT, AuditHistoryFilter.NONE, TestOrganizations.ORGANIZATION_ID);

        // THEN
        assertEquals(List.of(), rows);
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(ExportType.class)
    @DisplayName("getHeaders gives distinct readable labels without technical identifiers")
    void getHeaders_everyExportType_areReadableLabels(ExportType type) {
        // GIVEN / WHEN
        List<String> headers = formatter.getHeaders(type);

        // THEN
        assertEquals(headers.size(), Set.copyOf(headers).size(), "the labels must be distinct");
        for (String header : headers) {
            assertFalse(header.isBlank(), "a label must not be blank");
            assertFalse(header.matches(".*[a-z][A-Z].*"), header + " looks like a camelCase identifier");
            assertFalse(header.contains("_"), header + " looks like a snake_case identifier");
            assertFalse(header.matches("(?i).*\\bid\\b.*"), header + " exposes an identifier");
        }
    }

    @Test
    @DisplayName("getRows for a cohort report gives one value for each header")
    void getRows_cohortSummary_hasOneValuePerHeader() {
        // GIVEN
        when(cohortSummaryQuery.getCohortSummary("C-1")).thenReturn(List.of(new StudentActivitySummaryDto()));

        // WHEN
        List<String> headers = formatter.getHeaders(ExportType.COHORT_SUMMARY);
        List<List<String>> rows = formatter.getRows(ExportType.COHORT_SUMMARY, "C-1", GENERATED_AT, AuditHistoryFilter.NONE, TestOrganizations.ORGANIZATION_ID);

        // THEN
        assertEquals(headers.size(), rows.get(0).size());
    }

    @Test
    @DisplayName("getRows shows the names the resolver knows instead of the identifiers")
    void getRows_knownNames_replaceTheIds() {
        // GIVEN
        StudentActivitySummaryDto summary = StudentActivitySummaryDto.builder()
                .studentId(STUDENT_UUID).courseId(COURSE_UUID).build();
        when(cohortSummaryQuery.getCohortSummary(COURSE_UUID)).thenReturn(List.of(summary));
        when(nameResolver.studentNames(anyCollection(), eq(TestOrganizations.ORGANIZATION_ID))).thenReturn(Map.of(STUDENT_UUID, "Ana Pérez"));
        when(nameResolver.courseName(COURSE_UUID)).thenReturn(Optional.of("Programación IV 2026"));

        // WHEN
        List<List<String>> rows = formatter.getRows(ExportType.COHORT_SUMMARY, COURSE_UUID, GENERATED_AT, AuditHistoryFilter.NONE, TestOrganizations.ORGANIZATION_ID);

        // THEN
        assertEquals("Ana Pérez", rows.get(0).get(0));
        assertEquals("Programación IV 2026", rows.get(0).get(1));
    }

    @Test
    @DisplayName("getRows numbers the students whose name is unknown, so the rows stay apart")
    void getRows_unknownNames_useNumberedFallback() {
        // GIVEN: the resolver knows nobody
        StudentActivitySummaryDto first = StudentActivitySummaryDto.builder().studentId(STUDENT_UUID).build();
        StudentActivitySummaryDto second = StudentActivitySummaryDto.builder().studentId("other-id").build();
        when(cohortSummaryQuery.getCohortSummary("C-1")).thenReturn(List.of(first, second));

        // WHEN
        List<List<String>> rows = formatter.getRows(ExportType.COHORT_SUMMARY, "C-1", GENERATED_AT, AuditHistoryFilter.NONE, TestOrganizations.ORGANIZATION_ID);

        // THEN
        assertEquals("Alumno 1", rows.get(0).get(0));
        assertEquals("Alumno 2", rows.get(1).get(0));
    }

    @ParameterizedTest(name = "a name of \"{0}\" is replaced")
    @ValueSource(strings = {"", "   ", STUDENT_UUID})
    @DisplayName("getRows ignores a student name that is blank or is the identifier itself")
    void getRows_unusableStudentName_isReplacedByFallback(String name) {
        // GIVEN
        StudentActivitySummaryDto summary = StudentActivitySummaryDto.builder().studentId(STUDENT_UUID).build();
        when(cohortSummaryQuery.getCohortSummary("C-1")).thenReturn(List.of(summary));
        when(nameResolver.studentNames(anyCollection(), eq(TestOrganizations.ORGANIZATION_ID))).thenReturn(Map.of(STUDENT_UUID, name));

        // WHEN
        List<List<String>> rows = formatter.getRows(ExportType.COHORT_SUMMARY, "C-1", GENERATED_AT, AuditHistoryFilter.NONE, TestOrganizations.ORGANIZATION_ID);

        // THEN
        assertEquals("Alumno 1", rows.get(0).get(0));
    }

    @Test
    @DisplayName("getRows ignores a course name that is the identifier itself")
    void getRows_courseNameThatIsTheId_isReplacedByFallback() {
        // GIVEN
        StudentActivitySummaryDto summary = StudentActivitySummaryDto.builder()
                .studentId("std-1").courseId(COURSE_UUID).build();
        when(cohortSummaryQuery.getCohortSummary(COURSE_UUID)).thenReturn(List.of(summary));
        when(nameResolver.courseName(COURSE_UUID)).thenReturn(Optional.of(COURSE_UUID));

        // WHEN
        List<List<String>> rows = formatter.getRows(ExportType.COHORT_SUMMARY, COURSE_UUID, GENERATED_AT, AuditHistoryFilter.NONE, TestOrganizations.ORGANIZATION_ID);

        // THEN
        assertEquals("Curso sin nombre", rows.get(0).get(1));
    }

    @ParameterizedTest(name = "{0}")
    // DYNAMIC_METRICS has no rows by type: DynamicReportRowsTest covers its cells.
    // ORGANIZATION_SUMMARY rows come from the job filters: OrganizationSummaryRowsTest covers them.
    @EnumSource(value = ExportType.class, mode = EnumSource.Mode.EXCLUDE,
            names = {"AI_CONSUMPTION_METRICS", "DYNAMIC_METRICS", "ORGANIZATION_SUMMARY", "PARAMETERS_AUDIT"})
    @DisplayName("getRows never writes an identifier in any cell")
    void getRows_everyExportType_neverContainsAnUuid(ExportType type) {
        // GIVEN: the identifiers are UUIDs and no name is known
        StudentActivitySummaryDto summary = StudentActivitySummaryDto.builder()
                .studentId(STUDENT_UUID)
                .courseId(COURSE_UUID)
                .riskLevel(RiskLevel.RED)
                .build();
        lenient().when(cohortSummaryQuery.getCohortSummary(COURSE_UUID)).thenReturn(List.of(summary));

        // WHEN
        List<List<String>> rows = formatter.getRows(type, COURSE_UUID, GENERATED_AT, AuditHistoryFilter.NONE, TestOrganizations.ORGANIZATION_ID);

        // THEN
        assertFalse(rows.isEmpty());
        rows.forEach(row -> row.forEach(
                cell -> assertFalse(UUID_PATTERN.matcher(cell).find(), "UUID in cell: " + cell)));
    }

    @Test
    @DisplayName("getRows for STUDENTS_AT_RISK includes only RED and YELLOW students")
    void getRows_studentsAtRisk_filtersOnlyRedAndYellow() {
        // GIVEN
        StudentActivitySummaryDto red = StudentActivitySummaryDto.builder()
                .studentId("s-red").courseId("C-1").riskLevel(RiskLevel.RED).build();
        StudentActivitySummaryDto yellow = StudentActivitySummaryDto.builder()
                .studentId("s-yellow").courseId("C-1").riskLevel(RiskLevel.YELLOW).build();
        StudentActivitySummaryDto green = StudentActivitySummaryDto.builder()
                .studentId("s-green").courseId("C-1").riskLevel(RiskLevel.GREEN).build();
        when(cohortSummaryQuery.getCohortSummary("C-1")).thenReturn(List.of(red, yellow, green));

        // WHEN
        List<String> headers = formatter.getHeaders(ExportType.STUDENTS_AT_RISK);
        List<List<String>> rows = formatter.getRows(ExportType.STUDENTS_AT_RISK, "C-1", GENERATED_AT, AuditHistoryFilter.NONE, TestOrganizations.ORGANIZATION_ID);

        // THEN
        assertEquals(2, rows.size());
        assertEquals(headers.size(), rows.get(0).size());
        int riskCol = headers.indexOf("Nivel de riesgo");
        assertEquals(2, riskCol);
        assertEquals("Riesgo alto", rows.get(0).get(riskCol));
        assertEquals("Riesgo medio", rows.get(1).get(riskCol));
    }

    @Test
    @DisplayName("getRows for STUDENTS_AT_RISK returns empty when no student is at risk")
    void getRows_studentsAtRisk_whenNoneAtRisk_returnsEmpty() {
        // GIVEN
        StudentActivitySummaryDto green = StudentActivitySummaryDto.builder()
                .studentId("s-green").courseId("C-1").riskLevel(RiskLevel.GREEN).build();
        when(cohortSummaryQuery.getCohortSummary("C-1")).thenReturn(List.of(green));

        // WHEN
        List<List<String>> rows = formatter.getRows(ExportType.STUDENTS_AT_RISK, "C-1", GENERATED_AT, AuditHistoryFilter.NONE, TestOrganizations.ORGANIZATION_ID);

        // THEN
        assertEquals(0, rows.size());
    }

    @Test
    @DisplayName("getRows looks the students up in one call, not one by one")
    void getRows_manyStudents_looksNamesUpInOneCall() {
        // GIVEN
        StudentActivitySummaryDto first = StudentActivitySummaryDto.builder().studentId("s-1").build();
        StudentActivitySummaryDto second = StudentActivitySummaryDto.builder().studentId("s-2").build();
        StudentActivitySummaryDto third = StudentActivitySummaryDto.builder().studentId("s-3").build();
        when(cohortSummaryQuery.getCohortSummary("C-1")).thenReturn(List.of(first, second, third));

        // WHEN
        formatter.getRows(ExportType.COHORT_SUMMARY, "C-1", GENERATED_AT, AuditHistoryFilter.NONE, TestOrganizations.ORGANIZATION_ID);

        // THEN
        verify(nameResolver, times(1)).studentNames(anyCollection(), eq(TestOrganizations.ORGANIZATION_ID));
        verify(nameResolver, times(1)).courseName("C-1");
    }

    @Test
    @DisplayName("getCourseFileLabel gives the slug of the course name for the file name")
    void getCourseFileLabel_knownName_givesSlug() {
        // GIVEN
        when(nameResolver.courseName(COURSE_UUID)).thenReturn(Optional.of("Programación IV 2026"));

        // WHEN
        String label = formatter.getCourseFileLabel(COURSE_UUID);

        // THEN
        assertEquals("programacion-iv-2026", label);
    }

    @Test
    @DisplayName("getCourseFileLabel is empty when the course name is unknown")
    void getCourseFileLabel_unknownName_isEmpty() {
        // GIVEN / WHEN
        String label = formatter.getCourseFileLabel(COURSE_UUID);

        // THEN
        assertEquals("", label);
    }

    @Test
    @DisplayName("getCourseFileLabel never turns an identifier into a file name fragment")
    void getCourseFileLabel_nameThatIsTheId_isEmpty() {
        // GIVEN
        when(nameResolver.courseName(COURSE_UUID)).thenReturn(Optional.of(COURSE_UUID));

        // WHEN
        String label = formatter.getCourseFileLabel(COURSE_UUID);

        // THEN
        assertEquals("", label);
    }

    @Test
    @DisplayName("getCourseFileLabel for a platform export is empty and asks nobody")
    void getCourseFileLabel_noCourse_isEmpty() {
        // GIVEN / WHEN
        String label = formatter.getCourseFileLabel(null);

        // THEN
        assertEquals("", label);
        verifyNoInteractions(nameResolver);
    }

    @ParameterizedTest(name = "{0} is written as {1}")
    @CsvSource({"RED, Riesgo alto", "YELLOW, Riesgo medio", "GREEN, Riesgo bajo"})
    @DisplayName("getRows writes the risk level in words, as the screen does")
    void getRows_riskLevel_isWrittenInWords(RiskLevel level, String expected) {
        // GIVEN
        StudentActivitySummaryDto summary = StudentActivitySummaryDto.builder().riskLevel(level).build();
        when(cohortSummaryQuery.getCohortSummary("C-1")).thenReturn(List.of(summary));

        // WHEN
        List<List<String>> rows = formatter.getRows(ExportType.COHORT_SUMMARY, "C-1", GENERATED_AT, AuditHistoryFilter.NONE, TestOrganizations.ORGANIZATION_ID);

        // THEN
        assertEquals(expected, rows.get(0).get(STUDENT_HEADERS.indexOf("Nivel de riesgo")));
    }

    @Test
    @DisplayName("getRows writes the last activity in the engine zone, not in UTC")
    void getRows_lastActivity_usesEngineZone() {
        // GIVEN: 02:30 UTC of the 9th is 23:30 of the 8th in Cordoba (UTC-3)
        OffsetDateTime lastActivityAt = OffsetDateTime.of(2026, 10, 9, 2, 30, 0, 0, ZoneOffset.UTC);
        StudentActivitySummaryDto summary = StudentActivitySummaryDto.builder().lastActivityAt(lastActivityAt).build();
        when(cohortSummaryQuery.getCohortSummary("C-1")).thenReturn(List.of(summary));

        // WHEN
        List<List<String>> rows = formatter.getRows(ExportType.COHORT_SUMMARY, "C-1", GENERATED_AT, AuditHistoryFilter.NONE, TestOrganizations.ORGANIZATION_ID);

        // THEN
        assertEquals("08/10/2026 23:30", rows.get(0).get(STUDENT_HEADERS.indexOf("Última actividad")));
    }

    @Test
    @DisplayName("getRows takes the zone from the engine configuration")
    void getRows_customEngineZone_isHonoured() {
        // GIVEN: the engine works in UTC
        engineProperties.setZoneId(ZoneOffset.UTC);
        OffsetDateTime lastActivityAt = OffsetDateTime.of(2026, 10, 9, 2, 30, 0, 0, ZoneOffset.UTC);
        StudentActivitySummaryDto summary = StudentActivitySummaryDto.builder().lastActivityAt(lastActivityAt).build();
        when(cohortSummaryQuery.getCohortSummary("C-1")).thenReturn(List.of(summary));

        // WHEN
        List<List<String>> rows = formatter.getRows(ExportType.COHORT_SUMMARY, "C-1", GENERATED_AT, AuditHistoryFilter.NONE, TestOrganizations.ORGANIZATION_ID);

        // THEN
        assertEquals("09/10/2026 02:30", rows.get(0).get(STUDENT_HEADERS.indexOf("Última actividad")));
    }
}
