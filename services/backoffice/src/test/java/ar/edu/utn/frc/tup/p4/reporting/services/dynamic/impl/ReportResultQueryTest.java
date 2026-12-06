package ar.edu.utn.frc.tup.p4.reporting.services.dynamic.impl;

import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeErrorCode;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportDimension;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportDimensionFilterDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportRangeDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportRowDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportRunRequestDto;
import ar.edu.utn.frc.tup.p4.reporting.services.dynamic.engine.InvalidReportDefinitionException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Filters and order applied to the rows of a run before the page is cut:
 * dimension values kept or left out, metric bounds, and a sort of several
 * keys with the missing values last in both directions.
 */
@Tag("unit")
class ReportResultQueryTest {

    private static final List<ReportMetric> METRICS = List.of(ReportMetric.FAILURE_RATE,
            ReportMetric.ACTIVE_STUDENTS);

    private static final List<ReportDimension> GROUP_BY = List.of(ReportDimension.CHALLENGE);

    private static ReportRowDto row(String challenge, String failure, String students) {
        Map<ReportMetric, BigDecimal> values = new HashMap<>();
        if (failure != null) {
            values.put(ReportMetric.FAILURE_RATE, new BigDecimal(failure));
        }
        if (students != null) {
            values.put(ReportMetric.ACTIVE_STUDENTS, new BigDecimal(students));
        }
        return ReportRowDto.builder().dimensions(Map.of(ReportDimension.CHALLENGE, challenge)).values(values).build();
    }

    /** A 40 % over 10, B 40 % over 20, C no rate over 3, D 0 % over 8, UNKNOWN 90 % over 30. */
    private static List<ReportRowDto> rows() {
        return List.of(row("A", "40", "10"), row("B", "40", "20"), row("C", null, "3"), row("D", "0", "8"),
                row("UNKNOWN", "90", "30"));
    }

    private static ReportDimensionFilterDto challenges(String... values) {
        return ReportDimensionFilterDto.builder().dimension(ReportDimension.CHALLENGE).values(List.of(values)).build();
    }

    private static List<String> challengesOf(List<ReportRowDto> rows) {
        return rows.stream().map(row -> row.getDimensions().get(ReportDimension.CHALLENGE)).toList();
    }

    private static List<ReportRowDto> select(ReportRunRequestDto request) {
        return ReportResultQuery.of(request, METRICS, GROUP_BY).select(rows());
    }

    @Test
    @DisplayName("Without filters nor sort the rows keep the order of the engine")
    void select_nothingAsked_keepsTheEngineOrder() {
        // GIVEN / WHEN
        List<ReportRowDto> result = select(new ReportRunRequestDto());

        // THEN
        assertEquals(List.of("A", "B", "C", "D", "UNKNOWN"), challengesOf(result));
    }

    @Test
    @DisplayName("The hardest challenges: no UNKNOWN, a rate above 0, five students, worst first")
    void select_hardestChallenges_keepsTheRankableOnesWorstFirst() {
        // GIVEN
        ReportRunRequestDto request = ReportRunRequestDto.builder()
                .exclude(List.of(challenges("UNKNOWN")))
                .ranges(List.of(
                        ReportRangeDto.builder().metric(ReportMetric.FAILURE_RATE).min(BigDecimal.ZERO)
                                .minExclusive(true).build(),
                        ReportRangeDto.builder().metric(ReportMetric.ACTIVE_STUDENTS).min(new BigDecimal("5"))
                                .build()))
                .sort(List.of("FAILURE_RATE,desc", "ACTIVE_STUDENTS,desc", "CHALLENGE"))
                .build();

        // WHEN
        List<ReportRowDto> result = select(request);

        // THEN: B ties A on the rate and has more students
        assertEquals(List.of("B", "A"), challengesOf(result));
    }

    @Test
    @DisplayName("include keeps only the values listed, trimmed, in the order of the engine")
    void select_include_keepsOnlyTheListedValues() {
        // GIVEN
        ReportRunRequestDto request = ReportRunRequestDto.builder().include(List.of(challenges(" C ", "A"))).build();

        // WHEN / THEN
        assertEquals(List.of("A", "C"), challengesOf(select(request)));
    }

    @Test
    @DisplayName("order lists the rows in its order without a sort, the unlisted ones after, never filtered")
    void select_order_followsTheListedValuesAndKeepsTheRest() {
        // GIVEN
        ReportRunRequestDto listed = ReportRunRequestDto.builder().order(challenges("D", " B ")).build();
        ReportRunRequestDto sortedToo = ReportRunRequestDto.builder().order(challenges("D", "B"))
                .sort(List.of("CHALLENGE")).build();

        // WHEN / THEN: a sort wins over the order
        assertEquals(List.of("D", "B", "A", "C", "UNKNOWN"), challengesOf(select(listed)));
        assertEquals(List.of("A", "B", "C", "D", "UNKNOWN"), challengesOf(select(sortedToo)));
    }

    @Test
    @DisplayName("include_any keeps a row that meets one of its filters, and none when no filter has values")
    void select_includeAny_keepsTheRowsThatMeetOneFilter() {
        // GIVEN: a search that matched challenge B, and one that matched nothing
        ReportRunRequestDto matched = ReportRunRequestDto.builder()
                .includeAny(List.of(challenges("B"), challenges("D"))).build();
        ReportRunRequestDto nothing = ReportRunRequestDto.builder()
                .includeAny(List.of(ReportDimensionFilterDto.builder().dimension(ReportDimension.CHALLENGE)
                        .values(List.of()).build())).build();

        // WHEN / THEN
        assertEquals(List.of("B", "D"), challengesOf(select(matched)));
        assertEquals(List.of(), challengesOf(select(nothing)));
    }

    @Test
    @DisplayName("A missing value goes last in both directions and never meets a bound")
    void select_missingValue_goesLastAndFailsBounds() {
        // GIVEN
        ReportRunRequestDto ascending = ReportRunRequestDto.builder().sort(List.of("failure_rate")).build();
        ReportRunRequestDto descending = ReportRunRequestDto.builder().sort(List.of("FAILURE_RATE,DESC")).build();
        ReportRunRequestDto bounded = ReportRunRequestDto.builder()
                .ranges(List.of(ReportRangeDto.builder().metric(ReportMetric.FAILURE_RATE)
                        .max(new BigDecimal("50")).build()))
                .build();

        // WHEN / THEN
        assertEquals(List.of("D", "A", "B", "UNKNOWN", "C"), challengesOf(select(ascending)));
        assertEquals(List.of("UNKNOWN", "A", "B", "D", "C"), challengesOf(select(descending)));
        assertEquals(List.of("A", "B", "D"), challengesOf(select(bounded)));
    }

    @Test
    @DisplayName("A range with no bound, or empty filters, keep every row")
    void select_emptyRangeAndFilters_keepEveryRow() {
        // GIVEN
        ReportRunRequestDto request = ReportRunRequestDto.builder()
                .ranges(List.of(ReportRangeDto.builder().metric(ReportMetric.FAILURE_RATE).build()))
                .include(List.of()).exclude(List.of()).sort(List.of()).build();

        // WHEN / THEN
        assertEquals(5, select(request).size());
    }

    @Test
    @DisplayName("A dimension sorts by its value, descending too")
    void select_dimensionSort_ordersByTheValue() {
        // GIVEN
        ReportRunRequestDto request = ReportRunRequestDto.builder().sort(List.of("CHALLENGE,desc")).build();

        // WHEN / THEN
        assertEquals(List.of("UNKNOWN", "D", "C", "B", "A"), challengesOf(select(request)));
    }

    @Test
    @DisplayName("A key that is not a metric or a grouping of the report fails before the run")
    void of_keyOutOfTheReport_throws400WithTheField() {
        // GIVEN
        ReportRunRequestDto sort = ReportRunRequestDto.builder().sort(List.of("XP_EARNED,desc")).build();
        ReportRunRequestDto include = ReportRunRequestDto.builder()
                .include(List.of(ReportDimensionFilterDto.builder().dimension(ReportDimension.WEEK)
                        .values(List.of("2026-W40")).build())).build();
        ReportRunRequestDto range = ReportRunRequestDto.builder()
                .ranges(List.of(ReportRangeDto.builder().metric(ReportMetric.XP_EARNED).build())).build();
        ReportRunRequestDto order = ReportRunRequestDto.builder().order(ReportDimensionFilterDto.builder()
                .dimension(ReportDimension.COURSE).values(List.of("c-1")).build()).build();
        ReportRunRequestDto exclude = ReportRunRequestDto.builder()
                .exclude(List.of(ReportDimensionFilterDto.builder().dimension(ReportDimension.WEEK)
                        .values(List.of("2026-W40")).build())).build();
        ReportRunRequestDto includeAny = ReportRunRequestDto.builder()
                .includeAny(List.of(ReportDimensionFilterDto.builder().dimension(ReportDimension.WEEK)
                        .values(List.of("2026-W40")).build())).build();

        // WHEN
        InvalidReportDefinitionException bySort = assertThrows(InvalidReportDefinitionException.class,
                () -> ReportResultQuery.of(sort, METRICS, GROUP_BY));
        InvalidReportDefinitionException byInclude = assertThrows(InvalidReportDefinitionException.class,
                () -> ReportResultQuery.of(include, METRICS, GROUP_BY));
        InvalidReportDefinitionException byRange = assertThrows(InvalidReportDefinitionException.class,
                () -> ReportResultQuery.of(range, METRICS, GROUP_BY));
        InvalidReportDefinitionException byOrder = assertThrows(InvalidReportDefinitionException.class,
                () -> ReportResultQuery.of(order, METRICS, GROUP_BY));
        InvalidReportDefinitionException byExclude = assertThrows(InvalidReportDefinitionException.class,
                () -> ReportResultQuery.of(exclude, METRICS, GROUP_BY));
        InvalidReportDefinitionException byIncludeAny = assertThrows(InvalidReportDefinitionException.class,
                () -> ReportResultQuery.of(includeAny, METRICS, GROUP_BY));

        // THEN
        assertEquals(BackofficeErrorCode.BACKOFFICE_REPORT_FILTER_NOT_ALLOWED, bySort.getErrorCode());
        assertEquals("sort", bySort.getParams().get("field"));
        assertEquals("include", byInclude.getParams().get("field"));
        assertEquals("ranges", byRange.getParams().get("field"));
        assertEquals("order", byOrder.getParams().get("field"));
        assertEquals("exclude", byExclude.getParams().get("field"));
        assertEquals("include_any", byIncludeAny.getParams().get("field"));
    }
}
