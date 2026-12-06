package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.reporting.dtos.kpi.CourseKpiPageRequestDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.kpi.CsatKpiDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.kpi.NpsKpiDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.kpi.ParticipationKpiDto;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Filters and order of the page of CSAT KPIs by course: the courses asked for
 * in the order asked, the status, and every sortable column with the hidden
 * values last in both directions.
 */
@Tag("unit")
class CourseKpiPageFilterTest {

    private static CsatKpiDto kpi(String courseId, String status, String satisfied, long responses) {
        return CsatKpiDto.builder()
                .courseId(courseId)
                .status(status)
                .satisfiedPct(satisfied == null ? null : new BigDecimal(satisfied))
                .detractorPct(satisfied == null ? null : BigDecimal.TEN)
                .responses(responses)
                .abstentions(satisfied == null ? null : responses / 2)
                .nps(satisfied == null ? null : NpsKpiDto.builder().score(new BigDecimal(satisfied)).build())
                .participation(satisfied == null ? null
                        : ParticipationKpiDto.builder().ratePct(new BigDecimal(satisfied)).build())
                .build();
    }

    /** A: 80 % shown, B: hidden by sample, C: 50 % shown, D: survey still open. */
    private static List<CsatKpiDto> platform() {
        return List.of(
                kpi("A", "AVAILABLE", "80.0", 10),
                kpi("B", "INSUFFICIENT_SAMPLE", null, 2),
                kpi("C", "AVAILABLE", "50.0", 20),
                kpi("D", "AVAILABLE_AFTER_COURSE_CLOSE", null, 12));
    }

    private static List<String> idsOf(List<CsatKpiDto> kpis) {
        return kpis.stream().map(CsatKpiDto::getCourseId).toList();
    }

    @Test
    @DisplayName("Without courses, status or sort every course is listed by course id")
    void apply_noFilters_listsEveryCourseByCourseId() {
        // GIVEN
        List<CsatKpiDto> shuffled = List.of(platform().get(2), platform().get(0), platform().get(3),
                platform().get(1));

        // WHEN
        List<CsatKpiDto> result = CourseKpiPageFilter.apply(shuffled, new CourseKpiPageRequestDto());

        // THEN
        assertEquals(List.of("A", "B", "C", "D"), idsOf(result));
    }

    @Test
    @DisplayName("The courses asked for are kept in the order asked, repeated and unknown ones ignored")
    void apply_courseIds_keepsOnlyThemInTheOrderAsked() {
        // GIVEN
        CourseKpiPageRequestDto request = CourseKpiPageRequestDto.builder()
                .courseIds(List.of(" C ", "A", "C", "Z")).build();

        // WHEN
        List<CsatKpiDto> result = CourseKpiPageFilter.apply(platform(), request);

        // THEN
        assertEquals(List.of("C", "A"), idsOf(result));
    }

    @Test
    @DisplayName("An empty list of courses lists none")
    void apply_emptyCourseIds_listsNone() {
        // GIVEN
        CourseKpiPageRequestDto request = CourseKpiPageRequestDto.builder().courseIds(List.of()).build();

        // WHEN
        List<CsatKpiDto> result = CourseKpiPageFilter.apply(platform(), request);

        // THEN
        assertEquals(List.of(), idsOf(result));
    }

    @Test
    @DisplayName("The status filter ignores case, and a blank one applies no filter")
    void apply_status_keepsTheCoursesInThatStatus() {
        // GIVEN
        CourseKpiPageRequestDto available = CourseKpiPageRequestDto.builder().status("available").build();
        CourseKpiPageRequestDto blank = CourseKpiPageRequestDto.builder().status("  ").build();

        // WHEN
        List<CsatKpiDto> onlyAvailable = CourseKpiPageFilter.apply(platform(), available);
        List<CsatKpiDto> every = CourseKpiPageFilter.apply(platform(), blank);

        // THEN
        assertEquals(List.of("A", "C"), idsOf(onlyAvailable));
        assertEquals(4, every.size());
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource({
        "'satisfied_pct,asc', 'C,A,B,D'",
        "'satisfied_pct,desc', 'A,C,B,D'",
        "'SATISFIED_PCT', 'C,A,B,D'",
        "'detractor_pct,desc', 'A,C,B,D'",
        "'responses,asc', 'B,A,D,C'",
        "'responses,desc', 'C,D,A,B'",
        "'abstentions,desc', 'C,A,B,D'",
        "'nps,asc', 'C,A,B,D'",
        "'participation,desc', 'A,C,B,D'",
        "'status,asc', 'A,C,B,D'",
        "'status,desc', 'D,B,A,C'",
        "'course_id,desc', 'D,C,B,A'",
        "'course_id', 'A,B,C,D'"
    })
    @DisplayName("Every column sorts both ways, with the hidden values last and ties by course id")
    void apply_sort_ordersByTheColumn(String sort, String expected) {
        // GIVEN
        CourseKpiPageRequestDto request = CourseKpiPageRequestDto.builder().sort(sort).build();

        // WHEN
        List<CsatKpiDto> result = CourseKpiPageFilter.apply(platform(), request);

        // THEN
        assertEquals(Arrays.asList(expected.split(",")), idsOf(result));
    }

    @Test
    @DisplayName("A sort breaks its ties with the order of the courses asked for")
    void apply_sortWithCourseIds_breaksTiesWithTheOrderAsked() {
        // GIVEN: B and D are both hidden, asked for as D then B
        CourseKpiPageRequestDto request = CourseKpiPageRequestDto.builder()
                .courseIds(List.of("D", "C", "B", "A")).sort("satisfied_pct,desc").build();

        // WHEN
        List<CsatKpiDto> result = CourseKpiPageFilter.apply(platform(), request);

        // THEN
        assertEquals(List.of("A", "C", "D", "B"), idsOf(result));
    }

    @Test
    @DisplayName("An unknown status sorts after the known ones")
    void apply_unknownStatus_sortsLast() {
        // GIVEN
        List<CsatKpiDto> courses = List.of(kpi("X", "SOMETHING_NEW", null, 1), kpi("Y", "NO_DATA", null, 0));
        CourseKpiPageRequestDto request = CourseKpiPageRequestDto.builder().sort("status").build();

        // WHEN
        List<CsatKpiDto> result = CourseKpiPageFilter.apply(courses, request);

        // THEN
        assertEquals(List.of("Y", "X"), idsOf(result));
    }
}
