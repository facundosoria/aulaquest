package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.administration.services.AuditHistoryFilter;
import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.reporting.dtos.StudentActivitySummaryDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.ExportType;
import ar.edu.utn.frc.tup.p4.reporting.services.CohortSummaryQuery;
import ar.edu.utn.frc.tup.p4.reporting.services.ExportNameResolver;
import ar.edu.utn.frc.tup.p4.reporting.services.dynamic.engine.ReportEngineProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.when;

/**
 * The names of students and courses come from other services, so they are input
 * from outside. This test runs the real formatter and the real generator, and
 * checks that no cell of the file can start a formula in a spreadsheet.
 */
@Tag("unit")
@ExtendWith(MockitoExtension.class)
@DisplayName("Export pipeline: hostile names reach the CSV neutralized")
class ExportCsvSanitizationTest {

    private static final OffsetDateTime GENERATED_AT = OffsetDateTime.of(2026, 10, 8, 12, 0, 0, 0, ZoneOffset.UTC);

    /** Names that try to start a formula, in the shapes spreadsheets accept. */
    private static final List<String> HOSTILE_NAMES = List.of(
            "=HYPERLINK(\"http://evil.test\",\"click\")",
            "+cmd|' /C calc'!A0",
            "-2+3",
            "@SUM(1,2)",
            "\tpayload",
            " =1+1",
            "＝1+1");

    /** A cell that starts with a trigger, even after spaces, which the file must never have. */
    private static final Pattern RAW_TRIGGER =
            Pattern.compile("(^|,|\\r\\n)\\s*[=+\\-@\\t\\uFF1D\\uFF0B\\uFF0D\\uFF20]");

    @Mock
    private CohortSummaryQuery cohortSummaryQuery;

    @Mock
    private ExportNameResolver nameResolver;

    @Mock
    private ParameterAuditRows parameterAuditRows;

    @Mock
    private DynamicReportRows dynamicReportRows;

    private ReportDatasetFormatter formatter;

    private final CsvStreamGeneratorImpl generator = new CsvStreamGeneratorImpl();

    @BeforeEach
    void setUp() {
        ReportEngineProperties engineProperties = new ReportEngineProperties();
        formatter = new ReportDatasetFormatter(cohortSummaryQuery, engineProperties, nameResolver,
                parameterAuditRows,
                dynamicReportRows);
    }

    @Test
    @DisplayName("a cohort export with hostile student and course names has no cell that starts a formula")
    void export_hostileNames_neverStartAFormula() {
        // GIVEN: one student for each hostile name and a hostile course name
        List<StudentActivitySummaryDto> students = new ArrayList<>();
        Map<String, String> names = new HashMap<>();
        for (int i = 0; i < HOSTILE_NAMES.size(); i++) {
            String id = "std-" + i;
            students.add(StudentActivitySummaryDto.builder().studentId(id).courseId("C-1").build());
            names.put(id, HOSTILE_NAMES.get(i));
        }
        when(cohortSummaryQuery.getCohortSummary("C-1")).thenReturn(students);
        when(nameResolver.studentNames(anyCollection(), any())).thenReturn(names);
        when(nameResolver.courseName("C-1")).thenReturn(Optional.of("=1+1"));

        // WHEN
        byte[] bytes = generator.generateCsvBytes(formatter.getHeaders(ExportType.COHORT_SUMMARY),
                formatter.getRows(ExportType.COHORT_SUMMARY, "C-1", GENERATED_AT, AuditHistoryFilter.NONE, TestOrganizations.ORGANIZATION_ID));
        String csv = new String(bytes, StandardCharsets.UTF_8);

        // THEN
        assertFalse(RAW_TRIGGER.matcher(csv).find(), "a cell starts a formula in:\n" + csv);
        assertTrue(csv.contains("'=HYPERLINK"), csv);
        assertTrue(csv.contains("'+cmd"), csv);
        assertTrue(csv.contains("'-2+3"), csv);
        assertTrue(csv.contains("'＝1+1"), csv);
        assertTrue(csv.contains("'=1+1"), csv);
    }
}
