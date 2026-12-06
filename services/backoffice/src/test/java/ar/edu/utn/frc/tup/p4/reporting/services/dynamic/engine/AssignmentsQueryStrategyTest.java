package ar.edu.utn.frc.tup.p4.reporting.services.dynamic.engine;

import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportDimension;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportRowDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.PracticeCourseSummary;
import ar.edu.utn.frc.tup.p4.reporting.repositories.PracticeCourseSummaryRepository;
import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportScope;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric.ACTIVE_STUDENTS;
import static ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric.LATE_SUBMISSIONS;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@Tag("unit")
@ExtendWith(MockitoExtension.class)
@DisplayName("AssignmentsQueryStrategy")
class AssignmentsQueryStrategyTest {

    private static final UUID ORGANIZATION = UUID.fromString("11111111-1111-4111-8111-111111111111");

    private static final OffsetDateTime SYNCED_AT = OffsetDateTime.parse("2026-11-05T12:00:00Z");

    @Mock
    private PracticeCourseSummaryRepository summaries;

    private AssignmentsQueryStrategy strategy;

    @BeforeEach
    void setUp() {
        strategy = new AssignmentsQueryStrategy(summaries);
    }

    private static ReportPlan plan(List<ReportMetric> metrics, List<ReportDimension> groupBy) {
        return new ReportPlan(metrics, groupBy, List.of(), new ReportPlan.Period(LocalDate.of(2026, 9, 1),
                LocalDate.of(2026, 9, 30), Instant.parse("2026-09-01T03:00:00Z"),
                Instant.parse("2026-10-01T03:00:00Z"), ZoneOffset.UTC));
    }

    private static PracticeCourseSummary course(String courseId, int total, int submitted, int late) {
        return new PracticeCourseSummary(courseId, ORGANIZATION, total, submitted, late, SYNCED_AT);
    }

    @Test
    @DisplayName("execute - grouped by course: one row per course with its late attempts, ordered by course")
    void execute_groupedByCourse_buildsOneRowPerCourse() {
        // GIVEN: C-2 is listed before C-1 by the repository
        when(summaries.findAllByOrderByCourseIdAsc()).thenReturn(List.of(
                course("C-2", 40, 30, 9), course("C-1", 10, 8, 0)));

        // WHEN
        List<ReportRowDto> rows = strategy.execute(plan(List.of(LATE_SUBMISSIONS, ACTIVE_STUDENTS),
                List.of(ReportDimension.COURSE)), ReportScope.all());

        // THEN: the late attempts are a count, never a percentage, and only the metric of the family is a cell
        assertEquals(2, rows.size());
        assertEquals("C-1", rows.get(0).getDimensions().get(ReportDimension.COURSE));
        assertEquals(BigDecimal.ZERO, rows.get(0).getValues().get(LATE_SUBMISSIONS));
        assertEquals("C-2", rows.get(1).getDimensions().get(ReportDimension.COURSE));
        assertEquals(BigDecimal.valueOf(9), rows.get(1).getValues().get(LATE_SUBMISSIONS));
        assertEquals(List.of(LATE_SUBMISSIONS), List.copyOf(rows.get(1).getValues().keySet()));
    }

    @Test
    @DisplayName("execute - without grouping: a single row adds up the late attempts of every course")
    void execute_withoutGrouping_addsUpTheCourses() {
        // GIVEN
        when(summaries.findAllByOrderByCourseIdAsc()).thenReturn(List.of(
                course("C-1", 10, 8, 2), course("C-2", 40, 30, 9)));

        // WHEN
        List<ReportRowDto> rows = strategy.execute(plan(List.of(LATE_SUBMISSIONS), List.of()), ReportScope.all());

        // THEN
        assertEquals(1, rows.size());
        assertTrue(rows.get(0).getDimensions().isEmpty());
        assertEquals(BigDecimal.valueOf(11), rows.get(0).getValues().get(LATE_SUBMISSIONS));
    }

    @Test
    @DisplayName("execute - no course has counts: the single row keeps an empty cell, never zero")
    void execute_noCourseWithCounts_keepsAnEmptyCell() {
        // GIVEN
        when(summaries.findAllByOrderByCourseIdAsc()).thenReturn(List.of());

        // WHEN
        List<ReportRowDto> rows = strategy.execute(plan(List.of(LATE_SUBMISSIONS), List.of()), ReportScope.all());

        // THEN
        assertEquals(1, rows.size());
        assertNull(rows.get(0).getValues().get(LATE_SUBMISSIONS));
    }

    @Test
    @DisplayName("execute - grouped by course and no course has counts: there is no row to show")
    void execute_groupedByCourseWithoutCounts_returnsNoRows() {
        // GIVEN
        when(summaries.findAllByOrderByCourseIdAsc()).thenReturn(List.of());

        // WHEN
        List<ReportRowDto> rows = strategy.execute(plan(List.of(LATE_SUBMISSIONS),
                List.of(ReportDimension.COURSE)), ReportScope.all());

        // THEN
        assertTrue(rows.isEmpty());
    }

    @Test
    @DisplayName("execute - a single course scope reads only that course")
    void execute_singleCourseScope_readsOnlyThatCourse() {
        // GIVEN
        when(summaries.findById("C-7")).thenReturn(Optional.of(course("C-7", 12, 10, 4)));

        // WHEN
        List<ReportRowDto> rows = strategy.execute(plan(List.of(LATE_SUBMISSIONS), List.of()),
                ReportScope.ofCourse("C-7"));

        // THEN
        assertEquals(BigDecimal.valueOf(4), rows.get(0).getValues().get(LATE_SUBMISSIONS));
    }

    @Test
    @DisplayName("execute - a single course without counts: the cell stays empty")
    void execute_singleCourseWithoutCounts_keepsAnEmptyCell() {
        // GIVEN
        when(summaries.findById("C-7")).thenReturn(Optional.empty());

        // WHEN
        List<ReportRowDto> rows = strategy.execute(plan(List.of(LATE_SUBMISSIONS), List.of()),
                ReportScope.ofCourse("C-7"));

        // THEN
        assertNull(rows.get(0).getValues().get(LATE_SUBMISSIONS));
    }

    @Test
    @DisplayName("execute - no assignments metric in the plan: nothing is read")
    void execute_noAssignmentsMetric_readsNothing() {
        // GIVEN / WHEN
        List<ReportRowDto> rows = strategy.execute(plan(List.of(ACTIVE_STUDENTS), List.of()), ReportScope.all());

        // THEN
        assertTrue(rows.isEmpty());
        verifyNoInteractions(summaries);
    }

    @Test
    @DisplayName("runsAny - true only when the plan asks for a metric of the assignments family")
    void runsAny_planWithAndWithoutTheMetric_tellsWhichOne() {
        // GIVEN / WHEN / THEN
        assertTrue(AssignmentsQueryStrategy.runsAny(plan(List.of(ACTIVE_STUDENTS, LATE_SUBMISSIONS), List.of())));
        assertFalse(AssignmentsQueryStrategy.runsAny(plan(List.of(ACTIVE_STUDENTS), List.of())));
    }

    @Test
    @DisplayName("execute - joins the transaction of the scope, it never opens one of its own")
    void execute_declaresATransactionThatMustAlreadyExist() throws NoSuchMethodException {
        // GIVEN
        Transactional transactional = AssignmentsQueryStrategy.class
                .getMethod("execute", ReportPlan.class, ReportScope.class)
                .getAnnotation(Transactional.class);

        // THEN
        assertNotNull(transactional);
        assertEquals(Propagation.MANDATORY, transactional.propagation());
    }
}
