package ar.edu.utn.frc.tup.p4.reporting.services.dynamic.engine;

import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportDimension;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportRowDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.SurveyDimension;
import ar.edu.utn.frc.tup.p4.reporting.entities.SurveyNpsSummary;
import ar.edu.utn.frc.tup.p4.reporting.entities.SurveySummary;
import ar.edu.utn.frc.tup.p4.reporting.repositories.SurveyNpsSummaryRepository;
import ar.edu.utn.frc.tup.p4.reporting.repositories.SurveySummaryRepository;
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
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric.ACTIVE_STUDENTS;
import static ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric.CSAT_DETRACTOR_PCT;
import static ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric.CSAT_SATISFIED_PCT;
import static ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric.SURVEY_ABSTENTIONS;
import static ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric.SURVEY_RESPONSES;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@Tag("unit")
@ExtendWith(MockitoExtension.class)
@DisplayName("SurveyQueryStrategy")
class SurveyQueryStrategyTest {

    private static final int MINIMUM = 5;

    private static final UUID ORGANIZATION = UUID.fromString("11111111-1111-4111-8111-111111111111");

    private static final List<ReportMetric> SURVEY_METRICS =
            List.of(CSAT_SATISFIED_PCT, CSAT_DETRACTOR_PCT, SURVEY_RESPONSES, SURVEY_ABSTENTIONS);

    @Mock
    private SurveySummaryRepository summaries;

    @Mock
    private SurveyNpsSummaryRepository npsSummaries;

    @InjectMocks
    private SurveyQueryStrategy strategy;

    private static ReportPlan plan(List<ReportMetric> metrics, List<ReportDimension> groupBy) {
        return new ReportPlan(metrics, groupBy, List.of(), new ReportPlan.Period(LocalDate.of(2026, 9, 1),
                LocalDate.of(2026, 9, 30), Instant.parse("2026-09-01T03:00:00Z"),
                Instant.parse("2026-10-01T03:00:00Z"), ZoneOffset.UTC));
    }

    /** A survey: stars 1 to 5, abstentions, the people who submitted it, and whether it closed. */
    private static SurveySummary survey(String courseId, int[] stars, int abstentions, Integer submissions,
                                        boolean closed) {
        SurveySummary summary = new SurveySummary();
        summary.setCourseId(courseId);
        summary.setDimension(SurveyDimension.COURSE);
        summary.setOrganizationId(ORGANIZATION);
        summary.setOneStar(stars[0]);
        summary.setTwoStars(stars[1]);
        summary.setThreeStars(stars[2]);
        summary.setFourStars(stars[3]);
        summary.setFiveStars(stars[4]);
        summary.setAbstentions(abstentions);
        summary.setSubmissions(submissions);
        summary.setSurveyClosed(closed);
        return summary;
    }

    private static BigDecimal value(ReportRowDto row, ReportMetric metric) {
        return row.getValues().get(metric);
    }

    @Test
    @DisplayName("execute - platform scope grouped by course: one row per course, ordered by course, with the KPI values")
    void execute_platformGroupedByCourse_buildsOneRowPerCourse() {
        // GIVEN: C-2 has 10 answers (60 % satisfied, 20 % detractors); C-1 is listed after it by the repository
        when(summaries.findByDimensionOrderByCourseIdAsc(SurveyDimension.COURSE)).thenReturn(List.of(
                survey("C-2", new int[] {1, 1, 2, 3, 3}, 2, 12, true),
                survey("C-1", new int[] {0, 0, 0, 0, 6}, 0, 6, true)));
        when(npsSummaries.findAll()).thenReturn(List.of());

        // WHEN
        List<ReportRowDto> rows = strategy.execute(plan(SURVEY_METRICS, List.of(ReportDimension.COURSE)),
                ReportScope.all(), MINIMUM);

        // THEN
        assertEquals(2, rows.size());
        assertEquals("C-1", rows.get(0).getDimensions().get(ReportDimension.COURSE));
        assertEquals("C-2", rows.get(1).getDimensions().get(ReportDimension.COURSE));
        assertEquals(new BigDecimal("100.0"), value(rows.get(0), CSAT_SATISFIED_PCT));
        assertEquals(new BigDecimal("0.0"), value(rows.get(0), CSAT_DETRACTOR_PCT));
        assertEquals(new BigDecimal("60.0"), value(rows.get(1), CSAT_SATISFIED_PCT));
        assertEquals(new BigDecimal("20.0"), value(rows.get(1), CSAT_DETRACTOR_PCT));
        assertEquals(BigDecimal.valueOf(10), value(rows.get(1), SURVEY_RESPONSES));
        assertEquals(BigDecimal.valueOf(2), value(rows.get(1), SURVEY_ABSTENTIONS));
        assertEquals(SURVEY_METRICS, List.copyOf(rows.get(1).getValues().keySet()));
    }

    @Test
    @DisplayName("execute - fewer people than PAR-18: every value of the course stays empty, the count included")
    void execute_belowTheMinimumSample_hidesEveryValue() {
        // GIVEN: 4 people answered, PAR-18 asks for 5
        when(summaries.findByDimensionOrderByCourseIdAsc(SurveyDimension.COURSE)).thenReturn(List.of(
                survey("C-1", new int[] {0, 0, 1, 2, 1}, 0, 4, true)));
        when(npsSummaries.findAll()).thenReturn(List.of());

        // WHEN
        List<ReportRowDto> rows = strategy.execute(plan(SURVEY_METRICS, List.of(ReportDimension.COURSE)),
                ReportScope.all(), MINIMUM);

        // THEN
        assertEquals(1, rows.size());
        SURVEY_METRICS.forEach(metric -> assertNull(value(rows.get(0), metric), metric.name()));
    }

    @Test
    @DisplayName("execute - an open survey is hidden even with enough answers")
    void execute_openSurvey_hidesEveryValue() {
        // GIVEN
        when(summaries.findByDimensionOrderByCourseIdAsc(SurveyDimension.COURSE)).thenReturn(List.of(
                survey("C-1", new int[] {0, 0, 2, 4, 4}, 1, 11, false)));
        when(npsSummaries.findAll()).thenReturn(List.of());

        // WHEN
        List<ReportRowDto> rows = strategy.execute(plan(SURVEY_METRICS, List.of(ReportDimension.COURSE)),
                ReportScope.all(), MINIMUM);

        // THEN
        SURVEY_METRICS.forEach(metric -> assertNull(value(rows.get(0), metric), metric.name()));
    }

    @Test
    @DisplayName("execute - the minimum counts people, not answers: enough people with few answers still shows")
    void execute_enoughPeopleWithFewAnswers_showsTheValues() {
        // GIVEN: 6 people submitted, but only 3 rated the course (the rest abstained)
        when(summaries.findByDimensionOrderByCourseIdAsc(SurveyDimension.COURSE)).thenReturn(List.of(
                survey("C-1", new int[] {0, 0, 0, 1, 2}, 3, 6, true)));
        when(npsSummaries.findAll()).thenReturn(List.of());

        // WHEN
        List<ReportRowDto> rows = strategy.execute(plan(SURVEY_METRICS, List.of(ReportDimension.COURSE)),
                ReportScope.all(), MINIMUM);

        // THEN
        assertEquals(new BigDecimal("100.0"), value(rows.get(0), CSAT_SATISFIED_PCT));
        assertEquals(BigDecimal.valueOf(3), value(rows.get(0), SURVEY_RESPONSES));
        assertEquals(BigDecimal.valueOf(3), value(rows.get(0), SURVEY_ABSTENTIONS));
    }

    @Test
    @DisplayName("execute - a survey with no star answer shows no share, never a zero share")
    void execute_noStarAnswers_leavesTheSharesEmpty() {
        // GIVEN: the template had no CSAT scale, or everyone abstained
        when(summaries.findByDimensionOrderByCourseIdAsc(SurveyDimension.COURSE)).thenReturn(List.of(
                survey("C-1", new int[] {0, 0, 0, 0, 0}, 6, 6, true)));
        when(npsSummaries.findAll()).thenReturn(List.of());

        // WHEN
        List<ReportRowDto> rows = strategy.execute(plan(SURVEY_METRICS, List.of(ReportDimension.COURSE)),
                ReportScope.all(), MINIMUM);

        // THEN
        assertNull(value(rows.get(0), CSAT_SATISFIED_PCT));
        assertNull(value(rows.get(0), CSAT_DETRACTOR_PCT));
        assertEquals(BigDecimal.ZERO, value(rows.get(0), SURVEY_RESPONSES));
        assertEquals(BigDecimal.valueOf(6), value(rows.get(0), SURVEY_ABSTENTIONS));
    }

    @Test
    @DisplayName("execute - without grouping: one row that adds up only the courses that show their values")
    void execute_notGrouped_addsUpOnlyTheVisibleCourses() {
        // GIVEN: C-1 shows (10 answers, 7 satisfied); C-2 is below the minimum and C-3 is still open
        when(summaries.findByDimensionOrderByCourseIdAsc(SurveyDimension.COURSE)).thenReturn(List.of(
                survey("C-1", new int[] {1, 2, 0, 3, 4}, 1, 11, true),
                survey("C-2", new int[] {0, 0, 0, 0, 3}, 0, 3, true),
                survey("C-3", new int[] {0, 0, 0, 0, 20}, 0, 20, false)));
        when(npsSummaries.findAll()).thenReturn(List.of());

        // WHEN
        List<ReportRowDto> rows = strategy.execute(plan(SURVEY_METRICS, List.of()), ReportScope.all(), MINIMUM);

        // THEN
        assertEquals(1, rows.size());
        assertEquals(List.of(), List.copyOf(rows.get(0).getDimensions().keySet()));
        assertEquals(new BigDecimal("70.0"), value(rows.get(0), CSAT_SATISFIED_PCT));
        assertEquals(BigDecimal.valueOf(10), value(rows.get(0), SURVEY_RESPONSES));
    }

    @Test
    @DisplayName("execute - course scope: reads that course only, with its NPS row, never the whole table")
    void execute_courseScope_readsOnlyThatCourse() {
        // GIVEN
        when(summaries.findByCourseIdAndDimension("C-1", SurveyDimension.COURSE)).thenReturn(Optional.of(
                survey("C-1", new int[] {0, 1, 1, 2, 6}, 0, 10, true)));
        when(npsSummaries.findByCourseId("C-1")).thenReturn(Optional.of(new SurveyNpsSummary()));

        // WHEN
        List<ReportRowDto> rows = strategy.execute(plan(SURVEY_METRICS, List.of(ReportDimension.COURSE)),
                ReportScope.ofCourse("C-1"), MINIMUM);

        // THEN
        assertEquals(1, rows.size());
        assertEquals(new BigDecimal("80.0"), value(rows.get(0), CSAT_SATISFIED_PCT));
        verify(summaries, never()).findByDimensionOrderByCourseIdAsc(SurveyDimension.COURSE);
        verify(npsSummaries, never()).findAll();
    }

    @Test
    @DisplayName("execute - no survey arrived: nothing grouped by course, and an empty row when not grouped")
    void execute_noSurveys_hasNoRowsOrOneEmptyRow() {
        // GIVEN
        when(summaries.findByDimensionOrderByCourseIdAsc(SurveyDimension.COURSE)).thenReturn(List.of());
        when(npsSummaries.findAll()).thenReturn(List.of());

        // WHEN
        List<ReportRowDto> grouped = strategy.execute(plan(SURVEY_METRICS, List.of(ReportDimension.COURSE)),
                ReportScope.all(), MINIMUM);
        List<ReportRowDto> total = strategy.execute(plan(SURVEY_METRICS, List.of()), ReportScope.all(), MINIMUM);

        // THEN
        assertEquals(List.of(), grouped);
        assertEquals(1, total.size());
        SURVEY_METRICS.forEach(metric -> assertNull(value(total.get(0), metric), metric.name()));
    }

    @Test
    @DisplayName("execute - a plan without survey metrics reads nothing")
    void execute_noSurveyMetric_readsNothing() {
        // GIVEN / WHEN
        List<ReportRowDto> rows = strategy.execute(plan(List.of(ACTIVE_STUDENTS), List.of(ReportDimension.COURSE)),
                ReportScope.all(), MINIMUM);

        // THEN
        assertEquals(List.of(), rows);
        verifyNoInteractions(summaries, npsSummaries);
    }

    @Test
    @DisplayName("execute - only the survey metrics of a mixed plan become columns")
    void execute_mixedPlan_keepsOnlyTheSurveyMetrics() {
        // GIVEN
        when(summaries.findByDimensionOrderByCourseIdAsc(SurveyDimension.COURSE)).thenReturn(List.of(
                survey("C-1", new int[] {0, 0, 0, 0, 6}, 0, 6, true)));
        when(npsSummaries.findAll()).thenReturn(List.of());

        // WHEN
        List<ReportRowDto> rows = strategy.execute(
                plan(List.of(ACTIVE_STUDENTS, CSAT_SATISFIED_PCT), List.of(ReportDimension.COURSE)),
                ReportScope.all(), MINIMUM);

        // THEN
        assertEquals(List.of(CSAT_SATISFIED_PCT), List.copyOf(rows.get(0).getValues().keySet()));
    }

    @Test
    @DisplayName("execute - joins the transaction the scope was applied to and refuses to run without one")
    void execute_declaration_requiresTheTransactionOfTheScope() throws NoSuchMethodException {
        // GIVEN / WHEN
        Transactional transactional = SurveyQueryStrategy.class
                .getMethod("execute", ReportPlan.class, ReportScope.class, int.class)
                .getAnnotation(Transactional.class);

        // THEN
        assertNotNull(transactional);
        assertEquals(Propagation.MANDATORY, transactional.propagation());
    }
}
