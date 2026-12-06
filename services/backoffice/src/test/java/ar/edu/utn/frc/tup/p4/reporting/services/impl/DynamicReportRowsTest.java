package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportConfigDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportDimension;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportRowDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportTable;
import ar.edu.utn.frc.tup.p4.reporting.entities.RiskLevel;
import ar.edu.utn.frc.tup.p4.reporting.services.ExportNameResolver;
import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportScope;
import ar.edu.utn.frc.tup.p4.reporting.services.dynamic.ExecutableMetrics;
import ar.edu.utn.frc.tup.p4.reporting.services.dynamic.engine.DynamicReportExecutor;
import ar.edu.utn.frc.tup.p4.reporting.services.dynamic.engine.ReportEngineProperties;
import ar.edu.utn.frc.tup.p4.reporting.services.dynamic.engine.ReportPlan;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@Tag("unit")
@ExtendWith(MockitoExtension.class)
@DisplayName("DynamicReportRows")
class DynamicReportRowsTest {

    private static final LocalDate FIRST_DAY = LocalDate.of(2026, 10, 1);
    private static final LocalDate LAST_DAY = LocalDate.of(2026, 10, 28);
    private static final String PERIOD_CELL = "01/10/2026 – 28/10/2026";
    private static final ReportPlan.Period PERIOD = new ReportPlan.Period(FIRST_DAY, LAST_DAY,
            Instant.parse("2026-10-01T03:00:00Z"), Instant.parse("2026-10-29T03:00:00Z"),
            ZoneId.of("America/Argentina/Cordoba"));
    private static final ReportScope COURSE_SCOPE = ReportScope.ofCourse("C-1");
    private static final int MINIMUM_SAMPLE = 5;
    private static final String UUID_TEXT = "3f2b8c1e-9d4a-4e6b-8a7c-1b2d3e4f5a6b";

    @Mock
    private DynamicReportExecutor executor;

    @Mock
    private ExecutableMetrics executableMetrics;

    @Mock
    private ExportNameResolver nameResolver;

    private ReportEngineProperties engineProperties;

    private DynamicReportRows dynamicReportRows;

    @BeforeEach
    void setUp() {
        engineProperties = new ReportEngineProperties();
        dynamicReportRows = new DynamicReportRows(executor, engineProperties, executableMetrics, nameResolver);
    }

    private static ReportConfigDto definition(final List<ReportMetric> metrics,
                                              final List<ReportDimension> groupBy) {
        return ReportConfigDto.builder().courseId("C-1").metrics(metrics).groupBy(groupBy)
                .from(FIRST_DAY).to(LAST_DAY).build();
    }

    private static ReportRowDto row(final Map<ReportDimension, String> dimensions,
                                    final Map<ReportMetric, BigDecimal> values) {
        return ReportRowDto.builder().dimensions(dimensions).values(values).build();
    }

    // Stubs the engine for the plan the definition must produce; any other plan gets no rows.
    private void stubEngine(final ReportConfigDto definition, final List<ReportMetric> executable,
                            final ReportScope scope, final List<ReportRowDto> rows) {
        when(executableMetrics.of(definition.getMetrics())).thenReturn(executable);
        when(executor.execute(new ReportPlan(executable, definition.getGroupBy(),
                definition.getRiskLevels(), PERIOD), scope, MINIMUM_SAMPLE)).thenReturn(rows);
    }

    @Test
    @DisplayName("build writes the dimensions, the metrics and the period, with readable cells")
    void build_weekAndRisk_buildsHeadersCellsAndNumericColumns() {
        // GIVEN
        List<ReportMetric> metrics = List.of(ReportMetric.APPROVAL_RATE, ReportMetric.ACTIVE_STUDENTS);
        ReportConfigDto definition = definition(metrics,
                List.of(ReportDimension.WEEK, ReportDimension.RISK_LEVEL));
        stubEngine(definition, metrics, COURSE_SCOPE, List.of(
                row(Map.of(ReportDimension.WEEK, "2026-10-05", ReportDimension.RISK_LEVEL, "RED"),
                        Map.of(ReportMetric.APPROVAL_RATE, new BigDecimal("42.50"),
                                ReportMetric.ACTIVE_STUDENTS, BigDecimal.valueOf(3))),
                row(Map.of(ReportDimension.WEEK, "2026-10-05", ReportDimension.RISK_LEVEL, "GREEN"),
                        Map.of(ReportMetric.APPROVAL_RATE, new BigDecimal("88.00"),
                                ReportMetric.ACTIVE_STUDENTS, BigDecimal.valueOf(12)))));

        // WHEN
        ExportTable table = dynamicReportRows.build(definition, COURSE_SCOPE, MINIMUM_SAMPLE);

        // THEN
        assertThat(table.headers()).containsExactly("Semana", "Nivel de riesgo", "Tasa de aprobación (%)",
                "Alumnos activos", "Período");
        assertThat(table.rows()).containsExactly(
                List.of("Semana del 05/10/2026", "Riesgo alto", "42.50", "3", PERIOD_CELL),
                List.of("Semana del 05/10/2026", "Riesgo bajo", "88.00", "12", PERIOD_CELL));
        assertThat(table.numericColumns()).isEqualTo(Set.of(2, 3));
    }

    @Test
    @DisplayName("build leaves an empty cell where the engine has no data, never a 0")
    void build_nullMetricValue_writesAnEmptyCell() {
        // GIVEN
        List<ReportMetric> metrics = List.of(ReportMetric.AVG_RESOLUTION_TIME, ReportMetric.ACTIVE_STUDENTS);
        ReportConfigDto definition = definition(metrics, List.of(ReportDimension.RISK_LEVEL));
        Map<ReportMetric, BigDecimal> values = new HashMap<>();
        values.put(ReportMetric.AVG_RESOLUTION_TIME, null);
        values.put(ReportMetric.ACTIVE_STUDENTS, BigDecimal.ZERO);
        stubEngine(definition, metrics, COURSE_SCOPE,
                List.of(row(Map.of(ReportDimension.RISK_LEVEL, "YELLOW"), values)));

        // WHEN
        ExportTable table = dynamicReportRows.build(definition, COURSE_SCOPE, MINIMUM_SAMPLE);

        // THEN
        assertThat(table.rows()).containsExactly(List.of("Riesgo medio", "", "0", PERIOD_CELL));
    }

    @Test
    @DisplayName("build leaves out the metrics that cannot be computed, like a report run does")
    void build_unavailableMetric_hasNoColumn() {
        // GIVEN
        ReportConfigDto definition = definition(
                List.of(ReportMetric.APPROVAL_RATE, ReportMetric.CSAT_SATISFIED_PCT), List.of());
        List<ReportMetric> executable = List.of(ReportMetric.APPROVAL_RATE);
        stubEngine(definition, executable, COURSE_SCOPE,
                List.of(row(Map.of(), Map.of(ReportMetric.APPROVAL_RATE, new BigDecimal("75.00")))));

        // WHEN
        ExportTable table = dynamicReportRows.build(definition, COURSE_SCOPE, MINIMUM_SAMPLE);

        // THEN
        assertThat(table.headers()).containsExactly("Tasa de aprobación (%)", "Período");
        assertThat(table.rows()).containsExactly(List.of("75.00", PERIOD_CELL));
        assertThat(table.numericColumns()).isEqualTo(Set.of(0));
    }

    @Test
    @DisplayName("build with no rows from the engine writes the headers only")
    void build_noRows_writesHeadersWithoutRows() {
        // GIVEN
        List<ReportMetric> metrics = List.of(ReportMetric.ACTIVE_STUDENTS);
        ReportConfigDto definition = definition(metrics, List.of(ReportDimension.COURSE));
        stubEngine(definition, metrics, COURSE_SCOPE, List.of());

        // WHEN
        ExportTable table = dynamicReportRows.build(definition, COURSE_SCOPE, MINIMUM_SAMPLE);

        // THEN
        assertThat(table.headers()).containsExactly("Curso", "Alumnos activos", "Período");
        assertThat(table.rows()).isEmpty();
        verify(nameResolver, never()).courseNames(anyCollection());
    }

    @Test
    @DisplayName("build names the courses and calls an unnamed one by its position in the platform report")
    void build_platformCourses_usesNamesAndPositions() {
        // GIVEN
        ReportScope platform = ReportScope.all();
        List<ReportMetric> metrics = List.of(ReportMetric.ACTIVE_STUDENTS);
        ReportConfigDto definition = definition(metrics, List.of(ReportDimension.COURSE));
        stubEngine(definition, metrics, platform, List.of(
                row(Map.of(ReportDimension.COURSE, "c-1"), Map.of(ReportMetric.ACTIVE_STUDENTS, BigDecimal.TEN)),
                row(Map.of(ReportDimension.COURSE, "c-2"), Map.of(ReportMetric.ACTIVE_STUDENTS, BigDecimal.ONE)),
                row(Map.of(ReportDimension.COURSE, "c-3"), Map.of(ReportMetric.ACTIVE_STUDENTS, BigDecimal.ZERO))));
        when(nameResolver.courseNames(anyCollection())).thenReturn(Map.of("c-1", "Programación IV", "c-3", UUID_TEXT));

        // WHEN
        ExportTable table = dynamicReportRows.build(definition, platform, MINIMUM_SAMPLE);

        // THEN
        assertThat(table.rows()).containsExactly(
                List.of("Programación IV", "10", PERIOD_CELL),
                List.of("Curso 2", "1", PERIOD_CELL),
                List.of("Curso 3", "0", PERIOD_CELL));
    }

    @Test
    @DisplayName("build calls an unnamed course 'Curso sin nombre' in a report of one course")
    void build_singleCourseWithoutName_usesTheFallback() {
        // GIVEN
        List<ReportMetric> metrics = List.of(ReportMetric.ACTIVE_STUDENTS);
        ReportConfigDto definition = definition(metrics, List.of(ReportDimension.COURSE));
        stubEngine(definition, metrics, COURSE_SCOPE, List.of(
                row(Map.of(ReportDimension.COURSE, "C-1"), Map.of(ReportMetric.ACTIVE_STUDENTS, BigDecimal.TEN))));
        when(nameResolver.courseNames(anyCollection())).thenReturn(Map.of());

        // WHEN
        ExportTable table = dynamicReportRows.build(definition, COURSE_SCOPE, MINIMUM_SAMPLE);

        // THEN
        assertThat(table.rows()).containsExactly(List.of("Curso sin nombre", "10", PERIOD_CELL));
    }

    @Test
    @DisplayName("build falls back to the position when the name resolver answers nothing")
    void build_nullCourseNames_usesTheFallback() {
        // GIVEN
        List<ReportMetric> metrics = List.of(ReportMetric.ACTIVE_STUDENTS);
        ReportConfigDto definition = definition(metrics, List.of(ReportDimension.COURSE));
        stubEngine(definition, metrics, COURSE_SCOPE, List.of(
                row(Map.of(ReportDimension.COURSE, "C-1"), Map.of(ReportMetric.ACTIVE_STUDENTS, BigDecimal.ONE))));
        when(nameResolver.courseNames(anyCollection())).thenReturn(null);

        // WHEN
        ExportTable table = dynamicReportRows.build(definition, COURSE_SCOPE, MINIMUM_SAMPLE);

        // THEN
        assertThat(table.rows()).containsExactly(List.of("Curso sin nombre", "1", PERIOD_CELL));
    }

    @Test
    @DisplayName("build keeps a readable challenge, hides an identifier and names the unknown one")
    void build_challenges_neverWritesAnIdentifier() {
        // GIVEN
        List<ReportMetric> metrics = List.of(ReportMetric.WEEKLY_ACTIVITY);
        ReportConfigDto definition = definition(metrics, List.of(ReportDimension.CHALLENGE));
        stubEngine(definition, metrics, COURSE_SCOPE, List.of(
                row(Map.of(ReportDimension.CHALLENGE, "reto-1"), Map.of(ReportMetric.WEEKLY_ACTIVITY, BigDecimal.TEN)),
                row(Map.of(ReportDimension.CHALLENGE, UUID_TEXT), Map.of(ReportMetric.WEEKLY_ACTIVITY, BigDecimal.ONE)),
                row(Map.of(ReportDimension.CHALLENGE, "UNKNOWN"), Map.of(ReportMetric.WEEKLY_ACTIVITY, BigDecimal.TWO))));

        // WHEN
        ExportTable table = dynamicReportRows.build(definition, COURSE_SCOPE, MINIMUM_SAMPLE);

        // THEN
        assertThat(table.rows()).containsExactly(
                List.of("reto-1", "10", PERIOD_CELL),
                List.of("Desafío 2", "1", PERIOD_CELL),
                List.of("Desafío sin identificar", "2", PERIOD_CELL));
        assertThat(table.rows().stream().flatMap(List::stream)).noneMatch(cell -> cell.contains(UUID_TEXT));
    }

    @Test
    @DisplayName("build without a group-by writes one row of totals")
    void build_noGroupBy_writesOneRowOfTotals() {
        // GIVEN
        List<ReportMetric> metrics = List.of(ReportMetric.ACTIVE_STUDENTS, ReportMetric.XP_EARNED);
        ReportConfigDto definition = definition(metrics, List.of());
        stubEngine(definition, metrics, COURSE_SCOPE, List.of(
                row(Map.of(), Map.of(ReportMetric.ACTIVE_STUDENTS, BigDecimal.valueOf(25),
                        ReportMetric.XP_EARNED, new BigDecimal("1200.00")))));

        // WHEN
        ExportTable table = dynamicReportRows.build(definition, COURSE_SCOPE, MINIMUM_SAMPLE);

        // THEN
        assertThat(table.headers()).containsExactly("Alumnos activos", "XP ganada", "Período");
        assertThat(table.rows()).containsExactly(List.of("25", "1200.00", PERIOD_CELL));
        assertThat(table.numericColumns()).isEqualTo(Set.of(0, 1));
    }

    @Test
    @DisplayName("build gives every metric its own readable header")
    void build_everyMetric_hasADistinctHeader() {
        // GIVEN
        List<ReportMetric> metrics = Arrays.asList(ReportMetric.values());
        ReportConfigDto definition = definition(metrics, List.of());
        stubEngine(definition, metrics, COURSE_SCOPE, List.of(row(Map.of(), Map.of())));

        // WHEN
        ExportTable table = dynamicReportRows.build(definition, COURSE_SCOPE, MINIMUM_SAMPLE);

        // THEN
        assertThat(table.headers()).hasSize(ReportMetric.values().length + 1)
                .doesNotHaveDuplicates()
                .allSatisfy(header -> assertThat(header).isNotBlank());
        assertThat(table.rows().get(0)).hasSameSizeAs(table.headers());
    }

    @Test
    @DisplayName("build reads the days in the zone of the engine, without asking the period limits again")
    void build_customEngineZone_buildsThePeriodInThatZone() {
        // GIVEN: an engine that works in UTC; the plan must carry the instants of that zone
        engineProperties.setZoneId(ZoneOffset.UTC);
        List<ReportMetric> metrics = List.of(ReportMetric.ACTIVE_STUDENTS);
        ReportConfigDto definition = definition(metrics, List.of());
        ReportPlan.Period utcPeriod = new ReportPlan.Period(FIRST_DAY, LAST_DAY,
                Instant.parse("2026-10-01T00:00:00Z"), Instant.parse("2026-10-29T00:00:00Z"), ZoneOffset.UTC);
        when(executableMetrics.of(definition.getMetrics())).thenReturn(metrics);
        when(executor.execute(new ReportPlan(metrics, List.of(), List.of(), utcPeriod), COURSE_SCOPE, MINIMUM_SAMPLE))
                .thenReturn(List.of(row(Map.of(), Map.of(ReportMetric.ACTIVE_STUDENTS, BigDecimal.TEN))));

        // WHEN
        ExportTable table = dynamicReportRows.build(definition, COURSE_SCOPE, MINIMUM_SAMPLE);

        // THEN
        assertThat(table.rows()).containsExactly(List.of("10", PERIOD_CELL));
    }

    @Test
    @DisplayName("build writes the risk levels with the labels of the other exports")
    void build_everyRiskLevel_usesTheStudentLabels() {
        // GIVEN
        List<ReportMetric> metrics = List.of(ReportMetric.RISK_DISTRIBUTION);
        ReportConfigDto definition = definition(metrics, List.of(ReportDimension.RISK_LEVEL));
        stubEngine(definition, metrics, COURSE_SCOPE, List.of(
                row(Map.of(ReportDimension.RISK_LEVEL, RiskLevel.RED.name()),
                        Map.of(ReportMetric.RISK_DISTRIBUTION, BigDecimal.ONE)),
                row(Map.of(ReportDimension.RISK_LEVEL, RiskLevel.YELLOW.name()),
                        Map.of(ReportMetric.RISK_DISTRIBUTION, BigDecimal.TWO)),
                row(Map.of(ReportDimension.RISK_LEVEL, RiskLevel.GREEN.name()),
                        Map.of(ReportMetric.RISK_DISTRIBUTION, BigDecimal.TEN))));

        // WHEN
        ExportTable table = dynamicReportRows.build(definition, COURSE_SCOPE, MINIMUM_SAMPLE);

        // THEN
        assertThat(table.rows()).extracting(cells -> cells.get(0))
                .containsExactly("Riesgo alto", "Riesgo medio", "Riesgo bajo");
    }

    @Test
    @DisplayName("build writes an empty cell for a week the engine gives in a shape that cannot be read")
    void build_unreadableWeek_writesAnEmptyCellAndKeepsTheRow() {
        // GIVEN
        List<ReportMetric> metrics = List.of(ReportMetric.ACTIVE_STUDENTS);
        ReportConfigDto definition = definition(metrics, List.of(ReportDimension.WEEK));
        stubEngine(definition, metrics, COURSE_SCOPE, List.of(
                row(Map.of(ReportDimension.WEEK, "next monday"), Map.of(ReportMetric.ACTIVE_STUDENTS, BigDecimal.TEN))));

        // WHEN
        ExportTable table = dynamicReportRows.build(definition, COURSE_SCOPE, MINIMUM_SAMPLE);

        // THEN
        assertThat(table.rows()).containsExactly(List.of("", "10", PERIOD_CELL));
    }

    @Test
    @DisplayName("build writes an empty cell for a risk level it does not know")
    void build_unknownRiskLevel_writesAnEmptyCellAndKeepsTheRow() {
        // GIVEN
        List<ReportMetric> metrics = List.of(ReportMetric.RISK_DISTRIBUTION);
        ReportConfigDto definition = definition(metrics, List.of(ReportDimension.RISK_LEVEL));
        stubEngine(definition, metrics, COURSE_SCOPE, List.of(
                row(Map.of(ReportDimension.RISK_LEVEL, "PURPLE"), Map.of(ReportMetric.RISK_DISTRIBUTION, BigDecimal.ONE)),
                row(Map.of(ReportDimension.RISK_LEVEL, "RED"), Map.of(ReportMetric.RISK_DISTRIBUTION, BigDecimal.TWO))));

        // WHEN
        ExportTable table = dynamicReportRows.build(definition, COURSE_SCOPE, MINIMUM_SAMPLE);

        // THEN
        assertThat(table.rows()).containsExactly(
                List.of("", "1", PERIOD_CELL),
                List.of("Riesgo alto", "2", PERIOD_CELL));
    }

    @Test
    @DisplayName("build writes an empty cell for every dimension the engine gave no value")
    void build_dimensionsWithoutValue_writeEmptyCellsInsteadOfFailing() {
        // GIVEN
        List<ReportMetric> metrics = List.of(ReportMetric.ACTIVE_STUDENTS);
        ReportConfigDto definition = definition(metrics, List.of(ReportDimension.WEEK, ReportDimension.RISK_LEVEL,
                ReportDimension.COURSE, ReportDimension.CHALLENGE));
        Map<ReportDimension, String> withoutValues = new EnumMap<>(ReportDimension.class);
        for (ReportDimension dimension : ReportDimension.values()) {
            withoutValues.put(dimension, null);
        }
        stubEngine(definition, metrics, COURSE_SCOPE,
                List.of(row(withoutValues, Map.of(ReportMetric.ACTIVE_STUDENTS, BigDecimal.TEN))));

        // WHEN
        ExportTable table = dynamicReportRows.build(definition, COURSE_SCOPE, MINIMUM_SAMPLE);

        // THEN
        assertThat(table.rows()).containsExactly(List.of("", "", "", "", "10", PERIOD_CELL));
    }
}
