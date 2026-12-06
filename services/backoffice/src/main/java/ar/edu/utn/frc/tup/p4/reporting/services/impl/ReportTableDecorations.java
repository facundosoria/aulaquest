package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.administration.services.AuditHistoryFilter;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportReportMeta;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportTable;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.PdfTableLayout;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.PdfTableLayout.CellTone;
import ar.edu.utn.frc.tup.p4.reporting.entities.RiskLevel;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.IntStream;

/**
 * What a report adds around its table once its rows are known: the layout of
 * its PDF table, a summary of the rows on the cover and, for the audit, the
 * period and the filters it was asked with. The organization summary keeps
 * its own layout and is not decorated here.
 */
final class ReportTableDecorations {

    /** Widths of the cohort summary and teacher panel columns. */
    private static final List<Float> ACTIVITY_WEIGHTS = List.of(
            3f, 2.4f, 1f, 1.1f, 1.3f, 1.1f, 1.3f, 1f, 1.5f, 1.7f);

    /** Widths of the students at risk columns: the risk level comes third. */
    private static final List<Float> RISK_WEIGHTS = List.of(
            3f, 2.4f, 1.5f, 1f, 1.1f, 1.3f, 1.1f, 1.3f, 1f, 1.7f);

    /** Widths of the audit columns: the values need the most room. */
    private static final List<Float> AUDIT_WEIGHTS = List.of(
            1.25f, 1.7f, 1.35f, 2f, 2.6f, 2.6f, 1.6f, 1.5f);

    /** First numeric column of the cohort summary and teacher panel exports. */
    private static final int ACTIVITY_FIRST_NUMBER = 2;

    /** First numeric column of the students at risk export. */
    private static final int RISK_FIRST_NUMBER = 3;

    /** Numeric columns of both student exports: attempts, challenges and lives. */
    private static final int STUDENT_NUMBER_COLUMNS = 6;

    /** Events named one by one on the cover of the audit; the rest are added up. */
    private static final int AUDIT_TOP_EVENTS = 3;

    /** Separator of the parts of the applied filters. */
    private static final String LIST_SEPARATOR = ", ";

    private ReportTableDecorations() {
        // Static pieces only: nothing to build.
    }

    // A student export: numbers to the right, the risk in color, the course
    // left out when the cover names the only course, and how many students
    // fall in each risk level. riskFirst marks the students at risk export.
    static ExportReportMeta students(final ExportReportMeta meta, final ExportTable table,
                                     final ReportTexts texts, final boolean riskFirst,
                                     final boolean singleCourse) {
        final int firstNumber = riskFirst ? RISK_FIRST_NUMBER : ACTIVITY_FIRST_NUMBER;
        final int riskColumn = riskFirst ? StudentRows.RISK_RISK_COLUMN : StudentRows.ACTIVITY_RISK_COLUMN;
        final Map<String, CellTone> tones = Map.of(
                StudentRows.riskLabel(RiskLevel.RED, texts), CellTone.DANGER,
                StudentRows.riskLabel(RiskLevel.YELLOW, texts), CellTone.WARNING,
                StudentRows.riskLabel(RiskLevel.GREEN, texts), CellTone.POSITIVE);
        final PdfTableLayout layout = PdfTableLayout.readableLayout()
                .withColumnWeights(riskFirst ? RISK_WEIGHTS : ACTIVITY_WEIGHTS)
                .withNumericColumns(columnsFrom(firstNumber, STUDENT_NUMBER_COLUMNS))
                .withHiddenColumns(singleCourse ? Set.of(StudentRows.COURSE_COLUMN) : Set.of())
                .withTones(tones);
        final List<ExportReportMeta.Item> risks = new ArrayList<>();
        final Map<String, Long> counts = countBy(table.rows(), riskColumn, Function.identity());
        for (RiskLevel level : List.of(RiskLevel.RED, RiskLevel.YELLOW, RiskLevel.GREEN)) {
            final String label = StudentRows.riskLabel(level, texts);
            if (counts.containsKey(label)) {
                risks.add(new ExportReportMeta.Item(label, String.valueOf(counts.get(label))));
            }
        }
        return meta.withTableLayout(layout).withSecondaryInfo(risks);
    }

    // The administrative audit: period, time zone and filters on the cover,
    // the rows of each event, and a table without empty columns whose
    // repeated rows are drawn once. filter and courseName may be null.
    static ExportReportMeta audit(final ExportReportMeta meta, final ExportTable table, final ReportTexts texts,
                                  final AuditHistoryFilter filter, final ZoneId zone, final String courseName) {
        final AuditHistoryFilter effective = filter == null ? AuditHistoryFilter.NONE : filter;
        final List<ExportReportMeta.Item> info = new ArrayList<>(meta.info());
        info.add(new ExportReportMeta.Item(texts.get("label.period"), period(effective, zone, texts)));
        info.add(new ExportReportMeta.Item(texts.get("label.time_zone"), zoneName(zone, texts)));
        final PdfTableLayout layout = PdfTableLayout.readableLayout()
                .withColumnWeights(AUDIT_WEIGHTS)
                .withoutEmptyColumns()
                .withRepeatCountColumn(ParameterAuditRows.EVENT_COLUMN);
        return meta.withInfo(info)
                .withSecondaryInfo(eventCounts(table.rows(), texts))
                .withSubtitle(filters(effective, texts, courseName))
                .withTableLayout(layout);
    }

    /**
     * Decorates a report whose columns depend on its definition: the numbers
     * it declares are drawn to the right.
     * @param meta information of the report
     * @param table headers, rows and numeric columns of the report
     * @return the decorated information
     */
    static ExportReportMeta generic(final ExportReportMeta meta, final ExportTable table) {
        return meta.withTableLayout(PdfTableLayout.readableLayout().withNumericColumns(table.numericColumns()));
    }

    private static Set<Integer> columnsFrom(final int first, final int count) {
        return Set.copyOf(IntStream.range(first, first + count).boxed().toList());
    }

    private static List<ExportReportMeta.Item> eventCounts(final List<List<String>> rows, final ReportTexts texts) {
        final Map<String, Long> counts = countBy(rows, ParameterAuditRows.EVENT_COLUMN, Function.identity());
        final List<Map.Entry<String, Long>> ranked = counts.entrySet().stream()
                .sorted(Map.Entry.<String, Long>comparingByValue(Comparator.reverseOrder())
                        .thenComparing(Map.Entry.comparingByKey()))
                .toList();
        final List<ExportReportMeta.Item> items = new ArrayList<>();
        long others = 0;
        for (int i = 0; i < ranked.size(); i++) {
            final Map.Entry<String, Long> event = ranked.get(i);
            final boolean named = i < AUDIT_TOP_EVENTS || ranked.size() == AUDIT_TOP_EVENTS + 1;
            if (named) {
                items.add(new ExportReportMeta.Item(event.getKey(), String.valueOf(event.getValue())));
            } else {
                others += event.getValue();
            }
        }
        if (others > 0) {
            items.add(new ExportReportMeta.Item(texts.get("audit.summary.others"), String.valueOf(others)));
        }
        return items;
    }

    private static Map<String, Long> countBy(final List<List<String>> rows, final int column,
                                             final Function<String, String> key) {
        final Map<String, Long> counts = new LinkedHashMap<>();
        for (List<String> row : rows) {
            if (row != null && column < row.size() && row.get(column) != null && !row.get(column).isBlank()) {
                counts.merge(key.apply(row.get(column)), 1L, Long::sum);
            }
        }
        return counts;
    }

    private static String period(final AuditHistoryFilter filter, final ZoneId zone, final ReportTexts texts) {
        final String from = dateOf(filter.from(), zone, texts);
        final String to = dateOf(filter.to(), zone, texts);
        if (from == null && to == null) {
            return texts.get("audit.period.all");
        }
        if (to == null) {
            return texts.format("audit.period.from", from);
        }
        return from == null ? texts.format("audit.period.until", to) : texts.format("audit.period.range", from, to);
    }

    private static String dateOf(final Instant instant, final ZoneId zone, final ReportTexts texts) {
        return instant == null ? null : instant.atZone(zone).format(texts.dateFormatter());
    }

    // "Hora de Argentina (UTC-03:00)": the dates of the table are in this zone.
    private static String zoneName(final ZoneId zone, final ReportTexts texts) {
        final Locale locale = Locale.forLanguageTag(texts.get("locale.tag"));
        final ZoneOffset offset = zone.getRules().getOffset(Instant.now());
        final String utc = "UTC" + (ZoneOffset.UTC.equals(offset) ? "" : offset.getId());
        final String name = zone.getDisplayName(TextStyle.FULL, locale);
        final String capitalized = name.isEmpty() ? name : name.substring(0, 1).toUpperCase(locale) + name.substring(1);
        return capitalized + " (" + utc + ")";
    }

    // The filters a person chose, by their names; empty when there are none.
    private static String filters(final AuditHistoryFilter filter, final ReportTexts texts,
                                  final String courseName) {
        final AuditCellTexts cells = new AuditCellTexts(texts, ZoneOffset.UTC, Map.of());
        final List<String> parts = new ArrayList<>();
        filter.eventTypes().stream().map(cells::event).sorted().forEach(parts::add);
        filter.entityTypes().stream().map(cells::entityType).sorted().forEach(parts::add);
        if (filter.courseId() != null) {
            parts.add(ExportCells.isUsableName(courseName) ? courseName : texts.get("course.fallback"));
        }
        if (filter.resource() != null) {
            parts.add(ExportCells.redactIdentifiers(filter.resource()));
        }
        if (filter.actorId() != null) {
            parts.add(texts.get("audit.filter.actor"));
        }
        if (filter.text() != null) {
            parts.add("“" + ExportCells.redactIdentifiers(filter.text()) + "”");
        }
        final String chosen = parts.isEmpty() ? "" : texts.format("audit.filters", String.join(LIST_SEPARATOR, parts));
        // Report exports are left out unless asked for (exportable).
        if (filter.eventTypes().contains(ParameterAuditRows.REPORT_EXPORTED)) {
            return chosen;
        }
        final String excluded = texts.get("audit.filter.without_exports");
        return chosen.isEmpty() ? excluded : chosen + " · " + excluded;
    }
}
