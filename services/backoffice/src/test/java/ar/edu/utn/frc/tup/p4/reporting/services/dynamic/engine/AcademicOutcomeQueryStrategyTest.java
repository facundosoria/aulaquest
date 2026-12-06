package ar.edu.utn.frc.tup.p4.reporting.services.dynamic.engine;

import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportDimension;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportRowDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.CohortAcademicOutcome;
import ar.edu.utn.frc.tup.p4.reporting.repositories.CohortAcademicOutcomeRepository;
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
import java.time.ZoneOffset;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric.ACTIVE_STUDENTS;
import static ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric.CSAT_SATISFIED_PCT;
import static ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric.DROPOUT_RATE;
import static ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric.PROMOTION_RATE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@Tag("unit")
@ExtendWith(MockitoExtension.class)
@DisplayName("AcademicOutcomeQueryStrategy")
class AcademicOutcomeQueryStrategyTest {

    private static final int MINIMUM = 5;

    private static final UUID ORGANIZATION = UUID.fromString("11111111-1111-4111-8111-111111111111");

    private static final List<ReportMetric> OUTCOME_METRICS = List.of(PROMOTION_RATE, DROPOUT_RATE);

    @Mock
    private CohortAcademicOutcomeRepository outcomes;

    private ReportEngineProperties properties;

    private AcademicOutcomeQueryStrategy strategy;

    @BeforeEach
    void setUp() {
        properties = new ReportEngineProperties();
        strategy = new AcademicOutcomeQueryStrategy(outcomes, properties);
    }

    private static ReportPlan plan(List<ReportMetric> metrics, List<ReportDimension> groupBy) {
        return new ReportPlan(metrics, groupBy, List.of(), new ReportPlan.Period(LocalDate.of(2026, 9, 1),
                LocalDate.of(2026, 9, 30), Instant.parse("2026-09-01T03:00:00Z"),
                Instant.parse("2026-10-01T03:00:00Z"), ZoneOffset.UTC));
    }

    private static CohortAcademicOutcome cohort(String courseId, int validated, Map<String, Integer> counts) {
        CohortAcademicOutcome outcome = new CohortAcademicOutcome();
        outcome.setCourseId(courseId);
        outcome.setOrganizationId(ORGANIZATION);
        outcome.setValidatedEnrollments(validated);
        outcome.setStatusCounts(counts);
        return outcome;
    }

    private static BigDecimal value(ReportRowDto row, ReportMetric metric) {
        return row.getValues().get(metric);
    }

    @Test
    @DisplayName("execute - grouped by course: one row per cohort, ordered by course, with both rates as a percentage")
    void execute_groupedByCourse_buildsOneRowPerCohort() {
        // GIVEN: C-2 is listed before C-1 by the repository
        when(outcomes.findAllByOrderByCourseIdAsc()).thenReturn(List.of(
                cohort("C-2", 31, Map.of("PROMOTED", 20, "REGULAR", 8, "NOT_REGULAR", 2, "DROPPED_OUT", 1)),
                cohort("C-1", 8, Map.of("PROMOTED", 8))));

        // WHEN
        List<ReportRowDto> rows = strategy.execute(plan(OUTCOME_METRICS, List.of(ReportDimension.COURSE)),
                ReportScope.all(), MINIMUM);

        // THEN: C-2 promoted 20 of 31 (64.5 %), dropped out 1 of 31 (3.2 %)
        assertEquals(2, rows.size());
        assertEquals("C-1", rows.get(0).getDimensions().get(ReportDimension.COURSE));
        assertEquals(new BigDecimal("100.0"), value(rows.get(0), PROMOTION_RATE));
        assertEquals(new BigDecimal("0.0"), value(rows.get(0), DROPOUT_RATE));
        assertEquals("C-2", rows.get(1).getDimensions().get(ReportDimension.COURSE));
        assertEquals(new BigDecimal("64.5"), value(rows.get(1), PROMOTION_RATE));
        assertEquals(new BigDecimal("3.2"), value(rows.get(1), DROPOUT_RATE));
    }

    @Test
    @DisplayName("execute - a cohort below the minimum sample keeps its cells empty, never zero")
    void execute_belowTheMinimum_keepsTheCellsEmpty() {
        when(outcomes.findAllByOrderByCourseIdAsc()).thenReturn(List.of(
                cohort("C-1", MINIMUM - 1, Map.of("PROMOTED", 3, "DROPPED_OUT", 1))));

        List<ReportRowDto> rows = strategy.execute(plan(OUTCOME_METRICS, List.of(ReportDimension.COURSE)),
                ReportScope.all(), MINIMUM);

        assertEquals(1, rows.size());
        assertNull(value(rows.get(0), PROMOTION_RATE));
        assertNull(value(rows.get(0), DROPOUT_RATE));
    }

    @Test
    @DisplayName("execute - a cohort with exactly the minimum shows its rates")
    void execute_atTheMinimum_showsTheRates() {
        when(outcomes.findAllByOrderByCourseIdAsc()).thenReturn(List.of(
                cohort("C-1", MINIMUM, Map.of("PROMOTED", 3, "DROPPED_OUT", 2))));

        List<ReportRowDto> rows = strategy.execute(plan(OUTCOME_METRICS, List.of(ReportDimension.COURSE)),
                ReportScope.all(), MINIMUM);

        assertEquals(new BigDecimal("60.0"), value(rows.get(0), PROMOTION_RATE));
        assertEquals(new BigDecimal("40.0"), value(rows.get(0), DROPOUT_RATE));
    }

    @Test
    @DisplayName("execute - a cohort with no validated enrollments has no rate even with a minimum of zero")
    void execute_emptyCohort_hasNoRate() {
        when(outcomes.findAllByOrderByCourseIdAsc()).thenReturn(List.of(cohort("C-1", 0, Map.of())));

        List<ReportRowDto> rows = strategy.execute(plan(OUTCOME_METRICS, List.of(ReportDimension.COURSE)),
                ReportScope.all(), 0);

        assertNull(value(rows.get(0), PROMOTION_RATE));
        assertNull(value(rows.get(0), DROPOUT_RATE));
    }

    @Test
    @DisplayName("execute - a code nobody classified counts in the total but is neither a promotion nor a dropout")
    void execute_unclassifiedCode_countsOnlyInTheTotal() {
        when(outcomes.findAllByOrderByCourseIdAsc()).thenReturn(List.of(
                cohort("C-1", 10, Map.of("PROMOTED", 5, "EXEMPTED", 5))));

        List<ReportRowDto> rows = strategy.execute(plan(OUTCOME_METRICS, List.of(ReportDimension.COURSE)),
                ReportScope.all(), MINIMUM);

        assertEquals(new BigDecimal("50.0"), value(rows.get(0), PROMOTION_RATE));
        assertEquals(new BigDecimal("0.0"), value(rows.get(0), DROPOUT_RATE));
    }

    @Test
    @DisplayName("execute - the codes that count as a promotion or a dropout come from the configuration")
    void execute_configuredCodes_areTheOnesAdded() {
        // GIVEN: the product owner decides that REGULAR also is a promotion and NOT_REGULAR a dropout
        properties.setPromotedStatuses(new LinkedHashSet<>(Set.of("PROMOTED", "REGULAR")));
        properties.setDropoutStatuses(new LinkedHashSet<>(Set.of("DROPPED_OUT", "NOT_REGULAR")));
        when(outcomes.findAllByOrderByCourseIdAsc()).thenReturn(List.of(cohort("C-1", 10,
                Map.of("PROMOTED", 4, "REGULAR", 2, "NOT_REGULAR", 1, "DROPPED_OUT", 3))));

        List<ReportRowDto> rows = strategy.execute(plan(OUTCOME_METRICS, List.of(ReportDimension.COURSE)),
                ReportScope.all(), MINIMUM);

        assertEquals(new BigDecimal("60.0"), value(rows.get(0), PROMOTION_RATE));
        assertEquals(new BigDecimal("40.0"), value(rows.get(0), DROPOUT_RATE));
    }

    @Test
    @DisplayName("execute - without grouping, the total adds up only the cohorts that show their values")
    void execute_ungrouped_addsUpTheCohortsAboveTheMinimum() {
        // GIVEN: C-3 is below the minimum, so its 4 promotions do not enter the total
        when(outcomes.findAllByOrderByCourseIdAsc()).thenReturn(List.of(
                cohort("C-1", 10, Map.of("PROMOTED", 5, "DROPPED_OUT", 1)),
                cohort("C-2", 10, Map.of("PROMOTED", 7, "DROPPED_OUT", 3)),
                cohort("C-3", 4, Map.of("PROMOTED", 4))));

        List<ReportRowDto> rows = strategy.execute(plan(OUTCOME_METRICS, List.of()), ReportScope.all(), MINIMUM);

        // THEN: 12 promoted and 4 dropped out of 20
        assertEquals(1, rows.size());
        assertTrue(rows.get(0).getDimensions().isEmpty());
        assertEquals(new BigDecimal("60.0"), value(rows.get(0), PROMOTION_RATE));
        assertEquals(new BigDecimal("20.0"), value(rows.get(0), DROPOUT_RATE));
    }

    @Test
    @DisplayName("execute - without grouping and without cohorts the one row keeps its cells empty")
    void execute_ungroupedWithoutCohorts_keepsTheCellsEmpty() {
        when(outcomes.findAllByOrderByCourseIdAsc()).thenReturn(List.of());

        List<ReportRowDto> rows = strategy.execute(plan(OUTCOME_METRICS, List.of()), ReportScope.all(), MINIMUM);

        assertEquals(1, rows.size());
        assertNull(value(rows.get(0), PROMOTION_RATE));
        assertNull(value(rows.get(0), DROPOUT_RATE));
    }

    @Test
    @DisplayName("execute - grouped by course without cohorts returns no row")
    void execute_groupedWithoutCohorts_returnsNoRow() {
        when(outcomes.findAllByOrderByCourseIdAsc()).thenReturn(List.of());

        assertTrue(strategy.execute(plan(OUTCOME_METRICS, List.of(ReportDimension.COURSE)),
                ReportScope.all(), MINIMUM).isEmpty());
    }

    @Test
    @DisplayName("execute - a single course scope reads that cohort only")
    void execute_singleCourse_readsOnlyThatCohort() {
        when(outcomes.findById("C-1")).thenReturn(Optional.of(cohort("C-1", 10, Map.of("PROMOTED", 9, "DROPPED_OUT", 1))));

        List<ReportRowDto> rows = strategy.execute(plan(OUTCOME_METRICS, List.of(ReportDimension.COURSE)),
                ReportScope.ofCourse("C-1"), MINIMUM);

        assertEquals(1, rows.size());
        assertEquals(new BigDecimal("90.0"), value(rows.get(0), PROMOTION_RATE));
        verify(outcomes, never()).findAllByOrderByCourseIdAsc();
    }

    @Test
    @DisplayName("execute - a single course scope without counts has no row when grouped and empty cells when not")
    void execute_singleCourseWithoutCounts() {
        when(outcomes.findById("C-1")).thenReturn(Optional.empty());

        assertTrue(strategy.execute(plan(OUTCOME_METRICS, List.of(ReportDimension.COURSE)),
                ReportScope.ofCourse("C-1"), MINIMUM).isEmpty());
        List<ReportRowDto> total = strategy.execute(plan(OUTCOME_METRICS, List.of()), ReportScope.ofCourse("C-1"), MINIMUM);
        assertEquals(1, total.size());
        assertNull(value(total.get(0), PROMOTION_RATE));
    }

    @Test
    @DisplayName("execute - a report that asks for one of the two rates gets only that cell from this family")
    void execute_oneMetric_returnsOnlyThatCell() {
        when(outcomes.findAllByOrderByCourseIdAsc()).thenReturn(List.of(cohort("C-1", 10, Map.of("PROMOTED", 5))));

        List<ReportRowDto> rows = strategy.execute(plan(List.of(ACTIVE_STUDENTS, DROPOUT_RATE),
                List.of(ReportDimension.COURSE)), ReportScope.all(), MINIMUM);

        assertEquals(List.of(DROPOUT_RATE), List.copyOf(rows.get(0).getValues().keySet()));
        assertEquals(new BigDecimal("0.0"), value(rows.get(0), DROPOUT_RATE));
    }

    @Test
    @DisplayName("execute - a plan without a metric of this family reads nothing")
    void execute_otherFamilies_readsNothing() {
        List<ReportRowDto> rows = strategy.execute(plan(List.of(ACTIVE_STUDENTS, CSAT_SATISFIED_PCT),
                List.of(ReportDimension.COURSE)), ReportScope.all(), MINIMUM);

        assertTrue(rows.isEmpty());
        verifyNoInteractions(outcomes);
    }

    @Test
    @DisplayName("runsAny - true only when the plan asks for a promotion or a dropout rate")
    void runsAny_tellsWhetherThePlanNeedsThisFamily() {
        assertTrue(AcademicOutcomeQueryStrategy.runsAny(plan(List.of(ACTIVE_STUDENTS, PROMOTION_RATE), List.of())));
        assertTrue(AcademicOutcomeQueryStrategy.runsAny(plan(List.of(DROPOUT_RATE), List.of())));
        assertFalse(AcademicOutcomeQueryStrategy.runsAny(plan(List.of(ACTIVE_STUDENTS, CSAT_SATISFIED_PCT), List.of())));
    }

    @Test
    @DisplayName("execute - joins the transaction of the scope and never opens its own")
    void execute_requiresTheTransactionOfTheScope() throws NoSuchMethodException {
        Transactional transactional = AcademicOutcomeQueryStrategy.class.getMethod("execute", ReportPlan.class,
                ReportScope.class, int.class).getAnnotation(Transactional.class);

        assertNotNull(transactional);
        assertEquals(Propagation.MANDATORY, transactional.propagation());
    }
}
