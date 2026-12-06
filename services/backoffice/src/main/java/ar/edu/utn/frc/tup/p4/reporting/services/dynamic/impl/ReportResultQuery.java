package ar.edu.utn.frc.tup.p4.reporting.services.dynamic.impl;

import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeErrorCode;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportDimension;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportDimensionFilterDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportRangeDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportRowDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportRunRequestDto;
import ar.edu.utn.frc.tup.p4.reporting.services.dynamic.engine.InvalidReportDefinitionException;

import java.math.BigDecimal;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * Filters and orders the rows of a run before the page is cut, so the page
 * and its total cover every row and not one page. The engine computes the
 * whole report in memory; this only narrows and sorts what it returned.
 * Pure: no Spring, no I/O.
 */
final class ReportResultQuery {

    /** Separator between a sort key and its direction. */
    private static final String SEPARATOR = ",";

    /** Whether a row stays in the result. */
    private final Predicate<ReportRowDto> keep;

    /** Order of the rows, or null for the order of the engine. */
    private final Comparator<ReportRowDto> order;

    private ReportResultQuery(Predicate<ReportRowDto> keepParam, Comparator<ReportRowDto> orderParam) {
        this.keep = keepParam;
        this.order = orderParam;
    }

    // Read before the engine runs, so a key out of the report fails at once.
    /**
     * @param request the filters and the order of the request
     * @param metrics metrics the report asks for
     * @param groupBy dimensions the report groups by
     * @return the query, ready to apply to the rows of the run
     * @throws InvalidReportDefinitionException when a key is not in the report
     */
    static ReportResultQuery of(ReportRunRequestDto request, List<ReportMetric> metrics,
                                List<ReportDimension> groupBy) {
        Predicate<ReportRowDto> matches = dimensionFilter(request.getInclude(), groupBy, "include", true)
                .and(anyFilter(request.getIncludeAny(), groupBy))
                .and(dimensionFilter(request.getExclude(), groupBy, "exclude", false))
                .and(rangeFilter(request.getRanges(), metrics));
        Comparator<ReportRowDto> sorted = orderOf(request.getSort(), metrics, groupBy);
        Comparator<ReportRowDto> listed = listedOrderOf(request.getOrder(), groupBy);
        return new ReportResultQuery(matches, sorted == null ? listed : sorted);
    }

    // Names live in other services: a screen that sorts by name sends the
    // values in that order. A row whose value is not listed goes after them.
    private static Comparator<ReportRowDto> listedOrderOf(ReportDimensionFilterDto order,
                                                          List<ReportDimension> groupBy) {
        if (order == null) {
            return null;
        }
        ReportDimension dimension = order.getDimension();
        requireInReport(groupBy.contains(dimension), "order", String.valueOf(dimension));
        Map<String, Integer> positions = new HashMap<>();
        order.getValues().forEach(value -> positions.putIfAbsent(value.trim(), positions.size()));
        return Comparator.comparing(row -> positions.getOrDefault(row.getDimensions().get(dimension),
                Integer.MAX_VALUE));
    }

    /**
     * Keeps the rows the request asks for, in the order it asks.
     *
     * @param rows every row of the run, in the order of the engine
     * @return the matching rows, in the requested order
     */
    List<ReportRowDto> select(List<ReportRowDto> rows) {
        List<ReportRowDto> kept = rows.stream().filter(keep).toList();
        return order == null ? kept : kept.stream().sorted(order).toList();
    }

    private static Predicate<ReportRowDto> dimensionFilter(List<ReportDimensionFilterDto> filters,
                                                           List<ReportDimension> groupBy, String field,
                                                           boolean included) {
        Predicate<ReportRowDto> combined = row -> true;
        if (filters == null) {
            return combined;
        }
        for (ReportDimensionFilterDto filter : filters) {
            ReportDimension dimension = filter.getDimension();
            requireInReport(groupBy.contains(dimension), field, String.valueOf(dimension));
            Set<String> values = filter.getValues().stream().map(String::trim).collect(Collectors.toSet());
            combined = combined.and(row -> values.contains(row.getDimensions().get(dimension)) == included);
        }
        return combined;
    }

    // One filter is enough: a search matches a course or a challenge or a week.
    private static Predicate<ReportRowDto> anyFilter(List<ReportDimensionFilterDto> filters,
                                                     List<ReportDimension> groupBy) {
        if (filters == null || filters.isEmpty()) {
            return row -> true;
        }
        Predicate<ReportRowDto> combined = row -> false;
        for (ReportDimensionFilterDto filter : filters) {
            combined = combined.or(dimensionFilter(List.of(filter), groupBy, "include_any", true));
        }
        return combined;
    }

    private static Predicate<ReportRowDto> rangeFilter(List<ReportRangeDto> ranges, List<ReportMetric> metrics) {
        Predicate<ReportRowDto> combined = row -> true;
        if (ranges == null) {
            return combined;
        }
        for (ReportRangeDto range : ranges) {
            ReportMetric metric = range.getMetric();
            requireInReport(metrics.contains(metric), "ranges", String.valueOf(metric));
            combined = combined.and(row -> withinRange(row.getValues().get(metric), range));
        }
        return combined;
    }

    private static boolean withinRange(BigDecimal value, ReportRangeDto range) {
        if (value == null) {
            return range.getMin() == null && range.getMax() == null;
        }
        if (range.getMin() != null) {
            int comparison = value.compareTo(range.getMin());
            if (comparison < 0 || Boolean.TRUE.equals(range.getMinExclusive()) && comparison == 0) {
                return false;
            }
        }
        return range.getMax() == null || value.compareTo(range.getMax()) <= 0;
    }

    private static Comparator<ReportRowDto> orderOf(List<String> sort, List<ReportMetric> metrics,
                                                    List<ReportDimension> groupBy) {
        if (sort == null || sort.isEmpty()) {
            return null;
        }
        Comparator<ReportRowDto> combined = comparatorOf(sort.get(0).trim(), metrics, groupBy);
        for (String key : sort.subList(1, sort.size())) {
            combined = combined.thenComparing(comparatorOf(key.trim(), metrics, groupBy));
        }
        return combined;
    }

    // A missing value goes last whatever the direction: it is not a zero.
    private static Comparator<ReportRowDto> comparatorOf(String key, List<ReportMetric> metrics,
                                                         List<ReportDimension> groupBy) {
        int comma = key.indexOf(SEPARATOR);
        String name = (comma < 0 ? key : key.substring(0, comma)).trim().toUpperCase(Locale.ROOT);
        boolean descending = comma >= 0 && "desc".equalsIgnoreCase(key.substring(comma + 1).trim());
        for (ReportMetric metric : metrics) {
            if (metric.name().equals(name)) {
                return Comparator.comparing(row -> row.getValues().get(metric), nullsLast(descending));
            }
        }
        for (ReportDimension dimension : groupBy) {
            if (dimension.name().equals(name)) {
                return Comparator.comparing(row -> row.getDimensions().get(dimension), nullsLast(descending));
            }
        }
        throw notInReport("sort", name);
    }

    private static <T extends Comparable<T>> Comparator<T> nullsLast(boolean descending) {
        Comparator<T> natural = descending ? Comparator.<T>naturalOrder().reversed() : Comparator.naturalOrder();
        return Comparator.nullsLast(natural);
    }

    private static void requireInReport(boolean inReport, String field, String key) {
        if (!inReport) {
            throw notInReport(field, key);
        }
    }

    private static InvalidReportDefinitionException notInReport(String field, String key) {
        return new InvalidReportDefinitionException(BackofficeErrorCode.BACKOFFICE_REPORT_FILTER_NOT_ALLOWED,
                Map.of("field", field, "value", key),
                "%s names %s, which is not a metric or a grouping of the report".formatted(field, key));
    }
}
