package ar.edu.utn.frc.tup.p4.reporting.services.kpi;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Specification of the ADMIN platform view of HU13: consolidated KPIs plus a
 * per-course breakdown. Each course follows the same visibility rules as in
 * the course view (PAR-18 and survey closed). The consolidated adds only the
 * courses the breakdown shows, so subtracting them reveals nothing, and the
 * breakdown is never ordered by a metric (no ranking).
 */
@Tag("unit")
class PlatformCsatAggregatorTest {

    /** PAR-18 value used by the BDD scenarios of HU13. */
    private static final int MIN_RESPONSES = 5;

    private static CourseSurveyCounts course(String courseId, int oneStar, int twoStars, int threeStars,
                                             int fourStars, int fiveStars, int abstentions,
                                             boolean surveyClosed) {
        return new CourseSurveyCounts(courseId, new SurveyCounts(
                oneStar, twoStars, threeStars, fourStars, fiveStars, abstentions, surveyClosed));
    }

    private static CourseCsatKpi breakdownOf(PlatformCsatResult result, String courseId) {
        return result.byCourse().stream()
                .filter(entry -> entry.courseId().equals(courseId))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Course missing from the breakdown: " + courseId));
    }

    @Test
    @DisplayName("The consolidated KPI sums the distributions and abstentions of the courses")
    void aggregate_severalCourses_consolidatesDistributionAndAbstentions() {
        // GIVEN
        List<CourseSurveyCounts> courses = List.of(
                course("C-1", 0, 0, 0, 3, 2, 4, true),
                course("C-2", 2, 0, 0, 0, 3, 6, true));

        // WHEN
        PlatformCsatResult result = PlatformCsatAggregator.aggregate(courses, MIN_RESPONSES);

        // THEN
        CsatKpiResult consolidated = result.consolidated();
        assertEquals(KpiStatus.AVAILABLE, consolidated.status());
        assertEquals(10, consolidated.responses());
        assertEquals(List.of(2, 0, 0, 3, 5), consolidated.distribution());
        assertEquals(10, consolidated.abstentions());
        assertEquals("80.0", consolidated.satisfactionPercent().toPlainString());
        assertEquals("20.0", consolidated.detractorsPercent().toPlainString());
    }

    @Test
    @DisplayName("A course below PAR-18 is listed as insufficient and keeps only its answer count")
    void aggregate_smallCourse_isHiddenInTheBreakdown() {
        // GIVEN: C-2 has 3 answers, below the PAR-18 minimum
        List<CourseSurveyCounts> courses = List.of(
                course("C-1", 0, 0, 0, 5, 5, 0, true),
                course("C-2", 0, 0, 0, 3, 0, 0, true));

        // WHEN
        PlatformCsatResult result = PlatformCsatAggregator.aggregate(courses, MIN_RESPONSES);

        // THEN
        CsatKpiResult small = breakdownOf(result, "C-2").kpi();
        assertEquals(KpiStatus.INSUFFICIENT_SAMPLE, small.status());
        assertEquals(3, small.responses());
        assertTrue(small.distribution().isEmpty());
        assertNull(small.satisfactionPercent());
    }

    @Test
    @DisplayName("A course below PAR-18 is left out of the consolidated, so nobody can subtract it")
    void aggregate_smallCourse_isLeftOutOfTheConsolidated() {
        // GIVEN: a course of 10 answers and another of 3
        List<CourseSurveyCounts> courses = List.of(
                course("C-1", 0, 0, 0, 5, 5, 2, true),
                course("C-2", 0, 0, 0, 3, 0, 9, true));

        // WHEN
        PlatformCsatResult result = PlatformCsatAggregator.aggregate(courses, MIN_RESPONSES);

        // THEN
        CsatKpiResult consolidated = result.consolidated();
        assertEquals(10, consolidated.responses());
        assertEquals(List.of(0, 0, 0, 5, 5), consolidated.distribution());
        assertEquals(2, consolidated.abstentions());
    }

    @Test
    @DisplayName("A survey that has not closed is hidden in the breakdown and left out of the consolidated")
    void aggregate_openSurvey_isHiddenAndLeftOutOfTheConsolidated() {
        // GIVEN: C-2 has enough answers but its survey is still open
        List<CourseSurveyCounts> courses = List.of(
                course("C-1", 0, 0, 0, 5, 5, 0, true),
                course("C-2", 0, 0, 0, 5, 5, 0, false));

        // WHEN
        PlatformCsatResult result = PlatformCsatAggregator.aggregate(courses, MIN_RESPONSES);

        // THEN
        CsatKpiResult open = breakdownOf(result, "C-2").kpi();
        assertEquals(KpiStatus.AVAILABLE_AFTER_COURSE_CLOSE, open.status());
        assertEquals(10, open.responses());
        assertTrue(open.distribution().isEmpty());
        assertEquals(KpiStatus.AVAILABLE, result.consolidated().status());
        assertEquals(10, result.consolidated().responses());
    }

    @Test
    @DisplayName("When no course can be shown the consolidated is insufficient and counts no answers")
    void aggregate_noCourseCanBeShown_consolidatedIsInsufficient() {
        // GIVEN: one course too small and another still open
        List<CourseSurveyCounts> courses = List.of(
                course("C-1", 0, 0, 0, 2, 1, 0, true),
                course("C-2", 0, 0, 0, 5, 5, 0, false));

        // WHEN
        PlatformCsatResult result = PlatformCsatAggregator.aggregate(courses, MIN_RESPONSES);

        // THEN
        assertEquals(KpiStatus.INSUFFICIENT_SAMPLE, result.consolidated().status());
        assertEquals(0, result.consolidated().responses());
        assertNull(result.consolidated().satisfactionPercent());
    }

    @Test
    @DisplayName("The breakdown is sorted by course id, never by a metric: there is no ranking")
    void aggregate_anyOrder_sortsByCourseIdAndNotByValue() {
        // GIVEN: the best course comes first and the worst second, in reverse id order
        List<CourseSurveyCounts> courses = List.of(
                course("C-3", 0, 0, 0, 0, 10, 0, true),
                course("C-1", 10, 0, 0, 0, 0, 0, true),
                course("C-2", 0, 0, 10, 0, 0, 0, true));

        // WHEN
        PlatformCsatResult result = PlatformCsatAggregator.aggregate(courses, MIN_RESPONSES);

        // THEN
        assertEquals(List.of("C-1", "C-2", "C-3"),
                result.byCourse().stream().map(CourseCsatKpi::courseId).toList());
    }

    @Test
    @DisplayName("Without courses the consolidated answers no data and the breakdown is empty")
    void aggregate_noCourses_returnsNoData() {
        // GIVEN
        List<CourseSurveyCounts> courses = List.of();

        // WHEN
        PlatformCsatResult result = PlatformCsatAggregator.aggregate(courses, MIN_RESPONSES);

        // THEN
        assertEquals(KpiStatus.NO_DATA, result.consolidated().status());
        assertTrue(result.byCourse().isEmpty());
    }

    @Test
    @DisplayName("The same course twice is rejected: it would add its votes twice to the consolidated")
    void aggregate_repeatedCourseId_isRejected() {
        // GIVEN: for instance the rows of two dimensions of the same course
        List<CourseSurveyCounts> courses = List.of(
                course("C-1", 0, 0, 0, 5, 5, 0, true),
                course("C-1", 0, 0, 0, 5, 5, 0, true));

        // WHEN
        Executable aggregating = () -> PlatformCsatAggregator.aggregate(courses, MIN_RESPONSES);

        // THEN
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class, aggregating);
        assertTrue(error.getMessage().contains("C-1"), "The message must name the repeated course");
    }

    @Test
    @DisplayName("The list of courses is required")
    void aggregate_nullCourses_isRejected() {
        // GIVEN
        List<CourseSurveyCounts> courses = null;

        // WHEN
        Executable aggregating = () -> PlatformCsatAggregator.aggregate(courses, MIN_RESPONSES);

        // THEN
        assertThrows(NullPointerException.class, aggregating);
    }

    @Test
    @DisplayName("PAR-18 must be a positive integer, even without courses")
    void aggregate_nonPositiveMinimum_isRejected() {
        // GIVEN
        List<CourseSurveyCounts> someCourses = List.of(course("C-1", 0, 0, 0, 5, 5, 0, true));
        List<CourseSurveyCounts> noCourses = List.of();

        // WHEN
        Executable withCourses = () -> PlatformCsatAggregator.aggregate(someCourses, 0);
        Executable withoutCourses = () -> PlatformCsatAggregator.aggregate(noCourses, -1);

        // THEN
        assertThrows(IllegalArgumentException.class, withCourses);
        assertThrows(IllegalArgumentException.class, withoutCourses);
    }

    @Test
    @DisplayName("A closed course with exactly PAR-18 answers is AVAILABLE (lower boundary)")
    void aggregate_exactlyMinimumResponses_isAvailable() {
        // GIVEN: 5 responses, exactly the minimum
        List<CourseSurveyCounts> courses = List.of(course("C-1", 0, 0, 0, 5, 0, 0, true));

        // WHEN
        PlatformCsatResult result = PlatformCsatAggregator.aggregate(courses, MIN_RESPONSES);

        // THEN
        CsatKpiResult kpi = breakdownOf(result, "C-1").kpi();
        assertEquals(KpiStatus.AVAILABLE, kpi.status());
        assertEquals(5, kpi.responses());
        assertEquals(KpiStatus.AVAILABLE, result.consolidated().status());
        assertEquals("100.0", kpi.satisfactionPercent().toPlainString());
    }

    @Test
    @DisplayName("A closed course with zero answers is insufficient and adds nothing to the consolidated")
    void aggregate_zeroResponsesCourse_isInsufficient() {
        // GIVEN
        List<CourseSurveyCounts> courses = List.of(course("C-1", 0, 0, 0, 0, 0, 7, true));

        // WHEN
        PlatformCsatResult result = PlatformCsatAggregator.aggregate(courses, MIN_RESPONSES);

        // THEN
        CsatKpiResult kpi = breakdownOf(result, "C-1").kpi();
        assertEquals(KpiStatus.INSUFFICIENT_SAMPLE, kpi.status());
        assertEquals(0, kpi.responses());
        assertEquals(0, result.consolidated().responses());
        assertNull(result.consolidated().satisfactionPercent());
    }

    @Test
    @DisplayName("With minResponses equal to one a single closed answer is AVAILABLE")
    void aggregate_singleResponseWithMinimumOne_isAvailable() {
        // GIVEN
        List<CourseSurveyCounts> courses = List.of(course("C-1", 0, 0, 0, 0, 1, 0, true));

        // WHEN
        PlatformCsatResult result = PlatformCsatAggregator.aggregate(courses, 1);

        // THEN
        assertEquals(KpiStatus.AVAILABLE, result.consolidated().status());
        assertEquals(1, result.consolidated().responses());
    }

    @Test
    @DisplayName("A closed course with NPS and no CSAT answers does not break the platform view")
    void aggregate_courseWithNpsOnly_isAvailableAndConsolidates() {
        // GIVEN: C-1 had no CSAT scale (every star is zero) but 31 people submitted
        SurveyCounts counts = new SurveyCounts(0, 0, 0, 0, 0, 0, true, 40, 31);
        NpsCounts nps = new NpsCounts(0, 0, 1, 0, 1, 4, 4, 6, 8, 7);
        List<CourseSurveyCounts> courses = List.of(new CourseSurveyCounts("C-1", counts, nps));

        // WHEN
        PlatformCsatResult result = PlatformCsatAggregator.aggregate(courses, MIN_RESPONSES);

        // THEN: the course and the consolidated show their NPS and no CSAT shares
        CsatKpiResult course = breakdownOf(result, "C-1").kpi();
        assertEquals(KpiStatus.AVAILABLE, course.status());
        assertNull(course.satisfactionPercent());
        assertEquals(31, course.nps().responses());
        assertEquals(KpiStatus.AVAILABLE, result.consolidated().status());
        assertNull(result.consolidated().satisfactionPercent());
        assertEquals(31, result.consolidated().nps().responses());
    }

    @Test
    @DisplayName("R4 / A5: Consolidated sums NPS and participation only from visible courses")
    void aggregate_visibleAndHiddenCourses_consolidatesOnlyVisible() {
        // GIVEN: C-1 is visible (closed, 20 submissions >= 5); C-2 is hidden (closed, but only 3 submissions < 5)
        SurveyCounts counts1 = new SurveyCounts(0, 0, 0, 10, 10, 2, true, 40, 20);
        NpsCounts nps1 = new NpsCounts(0, 0, 0, 0, 0, 2, 2, 6, 5, 5);

        SurveyCounts counts2 = new SurveyCounts(0, 0, 0, 3, 0, 1, true, 30, 3);
        NpsCounts nps2 = new NpsCounts(1, 1, 1, 0, 0, 0, 0, 0, 0, 0);

        List<CourseSurveyCounts> courses = List.of(
                new CourseSurveyCounts("C-1", counts1, nps1),
                new CourseSurveyCounts("C-2", counts2, nps2));

        // WHEN
        PlatformCsatResult result = PlatformCsatAggregator.aggregate(courses, MIN_RESPONSES);

        // THEN: C-1 is AVAILABLE, C-2 is INSUFFICIENT_SAMPLE
        assertEquals(KpiStatus.AVAILABLE, breakdownOf(result, "C-1").kpi().status());
        assertEquals(KpiStatus.INSUFFICIENT_SAMPLE, breakdownOf(result, "C-2").kpi().status());

        // Consolidated sums ONLY C-1 (subtracting does not reveal C-2)
        CsatKpiResult consolidated = result.consolidated();
        assertEquals(KpiStatus.AVAILABLE, consolidated.status());
        assertEquals(20, consolidated.responses());
        assertEquals(2, consolidated.abstentions());

        // Participation in consolidated matches C-1 only
        assertNotNull(consolidated.participation());
        assertEquals(40, consolidated.participation().eligible());
        assertEquals(20, consolidated.participation().submissions());

        // NPS in consolidated matches C-1 only
        assertNotNull(consolidated.nps());
        assertEquals(20, consolidated.nps().responses());
        assertEquals("40.0", consolidated.nps().score().toPlainString());
    }
}
