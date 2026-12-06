package ar.edu.utn.frc.tup.p4.reporting.services.dynamic.engine;

import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportDimension;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportRowDto;
import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportScope;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric.ACTIVE_STUDENTS;
import static ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric.CSAT_SATISFIED_PCT;
import static ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric.DROPOUT_RATE;
import static ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric.LATE_SUBMISSIONS;
import static ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric.PROMOTION_RATE;
import static ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric.SURVEY_RESPONSES;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@Tag("unit")
@ExtendWith(MockitoExtension.class)
@DisplayName("DynamicReportExecutor")
class DynamicReportExecutorTest {

    private static final int MINIMUM = 5;

    private static final ReportScope SCOPE = ReportScope.all();

    @Mock
    private ActivityQueryStrategy activityStrategy;

    @Mock
    private SurveyQueryStrategy surveyStrategy;

    @Mock
    private AcademicOutcomeQueryStrategy outcomeStrategy;

    @Mock
    private AssignmentsQueryStrategy assignmentsStrategy;

    @InjectMocks
    private DynamicReportExecutor executor;

    private static ReportPlan plan(List<ReportMetric> metrics, List<ReportDimension> groupBy) {
        return new ReportPlan(metrics, groupBy, List.of(), new ReportPlan.Period(LocalDate.of(2026, 9, 1),
                LocalDate.of(2026, 9, 30), Instant.parse("2026-09-01T03:00:00Z"),
                Instant.parse("2026-10-01T03:00:00Z"), ZoneOffset.UTC));
    }

    private static ReportRowDto row(String course, Map<ReportMetric, BigDecimal> values) {
        Map<ReportDimension, String> dimensions = new LinkedHashMap<>();
        if (course != null) {
            dimensions.put(ReportDimension.COURSE, course);
        }
        return ReportRowDto.builder().dimensions(dimensions).values(values).build();
    }

    @Test
    @DisplayName("execute - no survey metric in the plan: the activity rows go out as the strategy gave them")
    void execute_noSurveyMetricInThePlan_returnsTheActivityRowsUntouched() {
        // GIVEN
        ReportPlan plan = plan(List.of(ACTIVE_STUDENTS), List.of(ReportDimension.COURSE));
        List<ReportRowDto> activityRows = List.of(row("C-1", Map.of(ACTIVE_STUDENTS, BigDecimal.TEN)));
        when(activityStrategy.execute(plan, SCOPE)).thenReturn(activityRows);

        // WHEN
        List<ReportRowDto> rows = executor.execute(plan, SCOPE, MINIMUM);

        // THEN: neither the survey, the academic outcome nor the assignments strategy is even asked
        assertSame(activityRows, rows);
        verifyNoInteractions(surveyStrategy, outcomeStrategy, assignmentsStrategy);
    }

    @Test
    @DisplayName("execute - activity and late submissions: one row per course, an empty cell where a family has none")
    void execute_activityAndLateSubmissions_joinsTheRowsOfEachCourse() {
        // GIVEN: C-1 and C-2 have activity, C-2 and C-3 have attempt counts
        ReportPlan plan = plan(List.of(ACTIVE_STUDENTS, LATE_SUBMISSIONS), List.of(ReportDimension.COURSE));
        when(activityStrategy.execute(plan, SCOPE)).thenReturn(List.of(
                row("C-1", Map.of(ACTIVE_STUDENTS, BigDecimal.valueOf(8))),
                row("C-2", Map.of(ACTIVE_STUDENTS, BigDecimal.valueOf(5)))));
        when(assignmentsStrategy.execute(plan, SCOPE)).thenReturn(List.of(
                row("C-2", Map.of(LATE_SUBMISSIONS, BigDecimal.valueOf(3))),
                row("C-3", Map.of(LATE_SUBMISSIONS, BigDecimal.valueOf(7)))));

        // WHEN
        List<ReportRowDto> rows = executor.execute(plan, SCOPE, MINIMUM);

        // THEN: ordered by course, a cell per metric of the plan, and the survey strategies stay untouched
        assertEquals(3, rows.size());
        assertEquals("C-1", rows.get(0).getDimensions().get(ReportDimension.COURSE));
        assertEquals(BigDecimal.valueOf(8), rows.get(0).getValues().get(ACTIVE_STUDENTS));
        assertNull(rows.get(0).getValues().get(LATE_SUBMISSIONS));
        assertEquals(BigDecimal.valueOf(5), rows.get(1).getValues().get(ACTIVE_STUDENTS));
        assertEquals(BigDecimal.valueOf(3), rows.get(1).getValues().get(LATE_SUBMISSIONS));
        assertNull(rows.get(2).getValues().get(ACTIVE_STUDENTS));
        assertEquals(BigDecimal.valueOf(7), rows.get(2).getValues().get(LATE_SUBMISSIONS));
        verifyNoInteractions(surveyStrategy, outcomeStrategy);
    }

    @Test
    @DisplayName("execute - a survey metric but no survey stored: the rows still carry its empty cell")
    void execute_surveyMetricWithoutAnySurvey_keepsAnEmptyCellPerMetric() {
        // GIVEN: C-1 has activity and the scope has no survey summary at all
        ReportPlan plan = plan(List.of(ACTIVE_STUDENTS, CSAT_SATISFIED_PCT), List.of(ReportDimension.COURSE));
        when(activityStrategy.execute(plan, SCOPE)).thenReturn(List.of(
                row("C-1", Map.of(ACTIVE_STUDENTS, BigDecimal.TEN))));
        when(surveyStrategy.execute(plan, SCOPE, MINIMUM)).thenReturn(List.of());

        // WHEN
        List<ReportRowDto> rows = executor.execute(plan, SCOPE, MINIMUM);

        // THEN: the same shape as when at least one survey exists, a cell per metric of the plan
        assertEquals(1, rows.size());
        assertEquals(List.of(ACTIVE_STUDENTS, CSAT_SATISFIED_PCT), List.copyOf(rows.get(0).getValues().keySet()));
        assertEquals(BigDecimal.TEN, rows.get(0).getValues().get(ACTIVE_STUDENTS));
        assertNull(rows.get(0).getValues().get(CSAT_SATISFIED_PCT));
    }

    @Test
    @DisplayName("execute - activity and survey metrics: one row per course with both families, ordered by course")
    void execute_bothFamiliesByCourse_joinsTheRowsOfEachCourse() {
        // GIVEN: C-1 and C-3 have activity, C-1 and C-2 have a survey
        ReportPlan plan = plan(List.of(ACTIVE_STUDENTS, CSAT_SATISFIED_PCT), List.of(ReportDimension.COURSE));
        when(activityStrategy.execute(plan, SCOPE)).thenReturn(List.of(
                row("C-1", Map.of(ACTIVE_STUDENTS, BigDecimal.valueOf(8))),
                row("C-3", Map.of(ACTIVE_STUDENTS, BigDecimal.valueOf(5)))));
        when(surveyStrategy.execute(plan, SCOPE, MINIMUM)).thenReturn(List.of(
                row("C-1", Map.of(CSAT_SATISFIED_PCT, new BigDecimal("70.0"))),
                row("C-2", Map.of(CSAT_SATISFIED_PCT, new BigDecimal("90.0")))));

        // WHEN
        List<ReportRowDto> rows = executor.execute(plan, SCOPE, MINIMUM);

        // THEN: a group one family does not have keeps its cell empty
        assertEquals(3, rows.size());
        assertEquals("C-1", rows.get(0).getDimensions().get(ReportDimension.COURSE));
        assertEquals(BigDecimal.valueOf(8), rows.get(0).getValues().get(ACTIVE_STUDENTS));
        assertEquals(new BigDecimal("70.0"), rows.get(0).getValues().get(CSAT_SATISFIED_PCT));
        assertEquals("C-2", rows.get(1).getDimensions().get(ReportDimension.COURSE));
        assertNull(rows.get(1).getValues().get(ACTIVE_STUDENTS));
        assertEquals(new BigDecimal("90.0"), rows.get(1).getValues().get(CSAT_SATISFIED_PCT));
        assertEquals("C-3", rows.get(2).getDimensions().get(ReportDimension.COURSE));
        assertEquals(BigDecimal.valueOf(5), rows.get(2).getValues().get(ACTIVE_STUDENTS));
        assertNull(rows.get(2).getValues().get(CSAT_SATISFIED_PCT));
        assertEquals(List.of(ACTIVE_STUDENTS, CSAT_SATISFIED_PCT), List.copyOf(rows.get(0).getValues().keySet()));
    }

    @Test
    @DisplayName("execute - not grouped: the activity row and the survey row become one")
    void execute_bothFamiliesNotGrouped_joinsIntoOneRow() {
        // GIVEN
        ReportPlan plan = plan(List.of(ACTIVE_STUDENTS, SURVEY_RESPONSES), List.of());
        when(activityStrategy.execute(plan, SCOPE)).thenReturn(List.of(
                row(null, Map.of(ACTIVE_STUDENTS, BigDecimal.valueOf(12)))));
        when(surveyStrategy.execute(plan, SCOPE, MINIMUM)).thenReturn(List.of(
                row(null, Map.of(SURVEY_RESPONSES, BigDecimal.valueOf(30)))));

        // WHEN
        List<ReportRowDto> rows = executor.execute(plan, SCOPE, MINIMUM);

        // THEN
        assertEquals(1, rows.size());
        assertEquals(BigDecimal.valueOf(12), rows.get(0).getValues().get(ACTIVE_STUDENTS));
        assertEquals(BigDecimal.valueOf(30), rows.get(0).getValues().get(SURVEY_RESPONSES));
    }

    @Test
    @DisplayName("execute - the activity strategy has no row: the survey rows still carry every column of the plan")
    void execute_onlySurveyRows_fillsTheActivityColumnsWithEmptyCells() {
        // GIVEN
        ReportPlan plan = plan(List.of(ACTIVE_STUDENTS, CSAT_SATISFIED_PCT), List.of(ReportDimension.COURSE));
        when(activityStrategy.execute(plan, SCOPE)).thenReturn(List.of());
        when(surveyStrategy.execute(plan, SCOPE, MINIMUM)).thenReturn(List.of(
                row("C-1", Map.of(CSAT_SATISFIED_PCT, new BigDecimal("55.5")))));

        // WHEN
        List<ReportRowDto> rows = executor.execute(plan, SCOPE, MINIMUM);

        // THEN
        assertEquals(1, rows.size());
        assertNull(rows.get(0).getValues().get(ACTIVE_STUDENTS));
        assertEquals(List.of(ACTIVE_STUDENTS, CSAT_SATISFIED_PCT), List.copyOf(rows.get(0).getValues().keySet()));
    }

    @Test
    @DisplayName("execute - activity, survey and academic outcome metrics: one row per course with the three families")
    void execute_threeFamiliesByCourse_joinsTheRowsOfEachCourse() {
        // GIVEN: C-1 has all three, C-2 only an archived cohort, C-3 only activity
        ReportPlan plan = plan(List.of(ACTIVE_STUDENTS, CSAT_SATISFIED_PCT, PROMOTION_RATE, DROPOUT_RATE),
                List.of(ReportDimension.COURSE));
        when(activityStrategy.execute(plan, SCOPE)).thenReturn(List.of(
                row("C-1", Map.of(ACTIVE_STUDENTS, BigDecimal.valueOf(8))),
                row("C-3", Map.of(ACTIVE_STUDENTS, BigDecimal.valueOf(5)))));
        when(surveyStrategy.execute(plan, SCOPE, MINIMUM)).thenReturn(List.of(
                row("C-1", Map.of(CSAT_SATISFIED_PCT, new BigDecimal("70.0")))));
        when(outcomeStrategy.execute(plan, SCOPE, MINIMUM)).thenReturn(List.of(
                row("C-1", Map.of(PROMOTION_RATE, new BigDecimal("64.5"), DROPOUT_RATE, new BigDecimal("3.2"))),
                row("C-2", Map.of(PROMOTION_RATE, new BigDecimal("50.0"), DROPOUT_RATE, new BigDecimal("10.0")))));

        // WHEN
        List<ReportRowDto> rows = executor.execute(plan, SCOPE, MINIMUM);

        // THEN: a cell per metric of the plan, empty where a family has no data for the course
        assertEquals(3, rows.size());
        assertEquals(List.of(ACTIVE_STUDENTS, CSAT_SATISFIED_PCT, PROMOTION_RATE, DROPOUT_RATE),
                List.copyOf(rows.get(0).getValues().keySet()));
        assertEquals(BigDecimal.valueOf(8), rows.get(0).getValues().get(ACTIVE_STUDENTS));
        assertEquals(new BigDecimal("70.0"), rows.get(0).getValues().get(CSAT_SATISFIED_PCT));
        assertEquals(new BigDecimal("64.5"), rows.get(0).getValues().get(PROMOTION_RATE));
        assertEquals("C-2", rows.get(1).getDimensions().get(ReportDimension.COURSE));
        assertNull(rows.get(1).getValues().get(ACTIVE_STUDENTS));
        assertNull(rows.get(1).getValues().get(CSAT_SATISFIED_PCT));
        assertEquals(new BigDecimal("10.0"), rows.get(1).getValues().get(DROPOUT_RATE));
        assertEquals("C-3", rows.get(2).getDimensions().get(ReportDimension.COURSE));
        assertNull(rows.get(2).getValues().get(PROMOTION_RATE));
    }

    @Test
    @DisplayName("execute - only academic outcome metrics: the survey strategy is not asked and every column is there")
    void execute_onlyOutcomeMetrics_doesNotAskTheSurveyStrategy() {
        // GIVEN
        ReportPlan plan = plan(List.of(ACTIVE_STUDENTS, PROMOTION_RATE), List.of(ReportDimension.COURSE));
        when(activityStrategy.execute(plan, SCOPE)).thenReturn(List.of());
        when(outcomeStrategy.execute(plan, SCOPE, MINIMUM)).thenReturn(List.of(
                row("C-1", Map.of(PROMOTION_RATE, new BigDecimal("80.0")))));

        // WHEN
        List<ReportRowDto> rows = executor.execute(plan, SCOPE, MINIMUM);

        // THEN
        assertEquals(1, rows.size());
        assertNull(rows.get(0).getValues().get(ACTIVE_STUDENTS));
        assertEquals(new BigDecimal("80.0"), rows.get(0).getValues().get(PROMOTION_RATE));
        verifyNoInteractions(surveyStrategy);
    }

    @Test
    @DisplayName("execute - joins the transaction the scope was applied to and refuses to run without one")
    void execute_declaration_requiresTheTransactionOfTheScope() throws NoSuchMethodException {
        // GIVEN / WHEN
        Transactional transactional = DynamicReportExecutor.class
                .getMethod("execute", ReportPlan.class, ReportScope.class, int.class)
                .getAnnotation(Transactional.class);

        // THEN
        assertNotNull(transactional);
        assertEquals(Propagation.MANDATORY, transactional.propagation());
    }

    @Test
    @DisplayName("execute - dimension value is null: rows are joined and sorted safely without NullPointerException")
    void execute_nullDimensionValue_sortsSafelyWithoutNpe() {
        // GIVEN
        ReportPlan plan = plan(List.of(ACTIVE_STUDENTS, CSAT_SATISFIED_PCT), List.of(ReportDimension.COURSE));
        Map<ReportDimension, String> nullDim = new LinkedHashMap<>();
        nullDim.put(ReportDimension.COURSE, null);
        ReportRowDto rowWithNullCourse = ReportRowDto.builder()
                .dimensions(nullDim)
                .values(Map.of(ACTIVE_STUDENTS, BigDecimal.ONE))
                .build();
        ReportRowDto rowWithCourse = row("C-1", Map.of(CSAT_SATISFIED_PCT, BigDecimal.TEN));

        when(activityStrategy.execute(plan, SCOPE)).thenReturn(List.of(rowWithNullCourse));
        when(surveyStrategy.execute(plan, SCOPE, MINIMUM)).thenReturn(List.of(rowWithCourse));

        // WHEN
        List<ReportRowDto> rows = executor.execute(plan, SCOPE, MINIMUM);

        // THEN
        assertEquals(2, rows.size());
        assertNull(rows.get(0).getDimensions().get(ReportDimension.COURSE));
        assertEquals("C-1", rows.get(1).getDimensions().get(ReportDimension.COURSE));
    }
}
