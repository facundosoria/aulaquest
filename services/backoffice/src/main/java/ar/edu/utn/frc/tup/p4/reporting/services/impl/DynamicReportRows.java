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
import ar.edu.utn.frc.tup.p4.reporting.services.dynamic.engine.ActivityAggregator;
import ar.edu.utn.frc.tup.p4.reporting.services.dynamic.engine.DynamicReportExecutor;
import ar.edu.utn.frc.tup.p4.reporting.services.dynamic.engine.ReportEngineProperties;
import ar.edu.utn.frc.tup.p4.reporting.services.dynamic.engine.ReportPlan;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * Rows of a DYNAMIC_METRICS export (US-15), the same for every file format.
 * It runs the dynamic report engine with the definition the export stored and
 * writes the rows the engine returns, all of them: the export is not paged.
 * Columns are the dimensions of the group-by, the metrics that can be computed
 * today and the period. A value without data is an empty cell, never 0, and
 * no identifier reaches a cell.
 */
@Component
@RequiredArgsConstructor
public class DynamicReportRows {

    /** Day shape of the exported cells, e.g. 05/10/2026. */
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    /** Header of the last column, which holds the period the report covers. */
    private static final String PERIOD_HEADER = "Período";

    /** Between the first and the last day of the period cell. */
    private static final String PERIOD_SEPARATOR = " – ";

    /** Start of the cell of a week, which the engine gives as the Monday of that week. */
    private static final String WEEK_PREFIX = "Semana del ";

    /** A value without data: an empty cell, never 0. */
    private static final String EMPTY = "";

    /** Label of a course without a usable name, in a report of one course. */
    private static final String COURSE_FALLBACK = "Curso sin nombre";

    /** Prefix of a course without a usable name, in a report of the platform. */
    private static final String COURSE_POSITION_PREFIX = "Curso ";

    /** Prefix of a challenge whose identifier must not reach the file. */
    private static final String CHALLENGE_POSITION_PREFIX = "Desafío ";

    /** Label of the attempts whose event does not say which challenge they belong to. */
    private static final String CHALLENGE_UNKNOWN = "Desafío sin identificar";

    /** Runs the metrics of every family the engine can compute. */
    private final DynamicReportExecutor executor;

    /** Time zone the days of the definition are read in. */
    private final ReportEngineProperties engineProperties;

    /** Tells which metrics can be computed today. */
    private final ExecutableMetrics executableMetrics;

    /** Tells how the courses are called. */
    private final ExportNameResolver nameResolver;

    /**
     * Runs the report and shapes its rows; it joins the read-only transaction
     * of the scope and refuses to run without one.
     * @param definition definition stored by the export, with its period resolved
     * @param scope data the job may read, already applied to the transaction
     * @param minimumSample PAR-18, read by the job before its transaction
     * @return the headers, the rows and the columns that hold numbers
     */
    public ExportTable build(final ReportConfigDto definition, final ReportScope scope, final int minimumSample) {
        final List<ReportMetric> metrics = executableMetrics.of(definition.getMetrics());
        final List<ReportDimension> dimensions = definition.getGroupBy();
        final ReportPlan plan = new ReportPlan(metrics, dimensions, definition.getRiskLevels(),
                periodOf(definition));
        final List<ReportRowDto> engineRows = executor.execute(plan, scope, minimumSample);

        final Map<String, String> courses = courseLabels(dimensions, engineRows, scope);
        final Map<String, String> challenges = challengeLabels(dimensions, engineRows);
        final String period = DAY.format(definition.getFrom()) + PERIOD_SEPARATOR + DAY.format(definition.getTo());
        final List<List<String>> rows = engineRows.stream()
                .map(row -> cellsOf(row, dimensions, metrics, courses, challenges, period))
                .toList();
        return new ExportTable(headersOf(dimensions, metrics), rows,
                numericColumns(dimensions.size(), metrics.size()));
    }

    // The days were resolved when the export was requested. Their limits are not
    // asked again here: this transaction runs under the RLS role, which cannot
    // read the system settings (SYS-05) and would abort.
    private ReportPlan.Period periodOf(final ReportConfigDto definition) {
        final ZoneId zone = engineProperties.getZoneId();
        final LocalDate first = definition.getFrom();
        final LocalDate last = definition.getTo();
        return new ReportPlan.Period(first, last, first.atStartOfDay(zone).toInstant(),
                last.plusDays(1).atStartOfDay(zone).toInstant(), zone);
    }

    // Names come in one call. A course without a usable name is called by its
    // position in the file, or "Curso sin nombre" when the report is of one course.
    private Map<String, String> courseLabels(final List<ReportDimension> dimensions,
                                             final List<ReportRowDto> rows, final ReportScope scope) {
        if (!dimensions.contains(ReportDimension.COURSE)) {
            return Map.of();
        }
        final Set<String> ids = new LinkedHashSet<>();
        for (ReportRowDto row : rows) {
            ids.add(row.getDimensions().get(ReportDimension.COURSE));
        }
        if (ids.isEmpty()) {
            return Map.of();
        }
        final Map<String, String> names = nameResolver.courseNames(ids);
        final Map<String, String> labels = new HashMap<>();
        int position = 0;
        for (String id : ids) {
            position++;
            final String name = names != null ? names.get(id) : null;
            labels.put(id, ExportCells.isUsableName(name) ? name : courseFallback(scope, position));
        }
        return labels;
    }

    private static String courseFallback(final ReportScope scope, final int position) {
        return scope.isAllCourses() ? COURSE_POSITION_PREFIX + position : COURSE_FALLBACK;
    }

    // The challenge keeps the value of the engine, as the screen shows it; one
    // that is an identifier is called by its position in the file instead.
    private static Map<String, String> challengeLabels(final List<ReportDimension> dimensions,
                                                       final List<ReportRowDto> rows) {
        if (!dimensions.contains(ReportDimension.CHALLENGE)) {
            return Map.of();
        }
        final Map<String, String> labels = new HashMap<>();
        int position = 0;
        for (ReportRowDto row : rows) {
            final String value = row.getDimensions().get(ReportDimension.CHALLENGE);
            if (!labels.containsKey(value)) {
                position++;
                labels.put(value, challengeLabel(value, position));
            }
        }
        return labels;
    }

    private static String challengeLabel(final String value, final int position) {
        if (ActivityAggregator.UNKNOWN_CHALLENGE.equals(value)) {
            return CHALLENGE_UNKNOWN;
        }
        return ExportCells.isIdentifier(value) ? CHALLENGE_POSITION_PREFIX + position : value;
    }

    private static List<String> headersOf(final List<ReportDimension> dimensions, final List<ReportMetric> metrics) {
        final List<String> headers = new ArrayList<>(dimensions.size() + metrics.size() + 1);
        for (ReportDimension dimension : dimensions) {
            headers.add(DynamicReportLabels.dimensionHeader(dimension));
        }
        for (ReportMetric metric : metrics) {
            headers.add(DynamicReportLabels.metricHeader(metric));
        }
        headers.add(PERIOD_HEADER);
        return headers;
    }

    private static List<String> cellsOf(final ReportRowDto row, final List<ReportDimension> dimensions,
                                        final List<ReportMetric> metrics, final Map<String, String> courses,
                                        final Map<String, String> challenges, final String period) {
        final List<String> cells = new ArrayList<>(dimensions.size() + metrics.size() + 1);
        for (ReportDimension dimension : dimensions) {
            cells.add(dimensionCell(dimension, row.getDimensions().get(dimension), courses, challenges));
        }
        for (ReportMetric metric : metrics) {
            final BigDecimal value = row.getValues().get(metric);
            cells.add(value == null ? EMPTY : value.toPlainString());
        }
        cells.add(period);
        return cells;
    }

    // A value of the engine this file cannot read is an empty cell: one odd value
    // must not turn the whole export into a failed job.
    private static String dimensionCell(final ReportDimension dimension, final String value,
                                        final Map<String, String> courses, final Map<String, String> challenges) {
        if (value == null) {
            return EMPTY;
        }
        return switch (dimension) {
            case WEEK -> weekCell(value);
            case RISK_LEVEL -> riskCell(value);
            case COURSE -> courses.getOrDefault(value, EMPTY);
            case CHALLENGE -> challenges.getOrDefault(value, EMPTY);
        };
    }

    private static String weekCell(final String value) {
        try {
            return WEEK_PREFIX + DAY.format(LocalDate.parse(value));
        } catch (DateTimeParseException unreadable) {
            return EMPTY;
        }
    }

    private static String riskCell(final String value) {
        try {
            return StudentRows.riskLabel(RiskLevel.valueOf(value));
        } catch (IllegalArgumentException unknown) {
            return EMPTY;
        }
    }

    // The metrics are the columns right after the dimensions.
    private static Set<Integer> numericColumns(final int firstColumn, final int count) {
        return IntStream.range(firstColumn, firstColumn + count).boxed().collect(Collectors.toSet());
    }
}
