package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.reporting.dtos.export.CourseSummaryItemDto;
import org.springframework.util.StringUtils;

import java.text.MessageFormat;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Formats one course snapshot into ten localized operational table cells
 * for Day-0/Day-1 ORGANIZATION_SUMMARY exports.
 */
final class OrganizationSummaryCellFormatter {

    /** Placeholder shown when optional course metadata is absent. */
    private static final String EM_DASH = "—";

    /** Percentage scale multiplier for capacity ratios. */
    private static final double PERCENT_SCALE = 100.0d;

    /** Bundle keys keyed by normalized cohort lifecycle status. */
    private static final Map<String, String> STATUS_KEYS = Map.of(
            "ACTIVE", "cell.status.active",
            "DRAFT", "cell.status.draft",
            "ARCHIVED", "cell.status.archived");

    /** Bundle keys keyed by normalized course delivery modality. */
    private static final Map<String, String> MODALITY_KEYS = Map.of(
            "IN_PERSON", "kpi.modality.in_person",
            "PRESENCIAL", "kpi.modality.in_person",
            "VIRTUAL", "kpi.modality.virtual",
            "ONLINE", "kpi.modality.virtual",
            "HYBRID", "kpi.modality.hybrid",
            "HIBRIDA", "kpi.modality.hybrid",
            "HÍBRIDA", "kpi.modality.hybrid");

    /** Bundle keys keyed by normalized course visibility setting. */
    private static final Map<String, String> VISIBILITY_KEYS = Map.of(
            "PUBLIC", "kpi.visibility.public",
            "PUBLICA", "kpi.visibility.public",
            "PÚBLICA", "kpi.visibility.public",
            "PRIVATE", "kpi.visibility.private",
            "PRIVADA", "kpi.visibility.private",
            "INVITE_ONLY", "kpi.visibility.invite_only",
            "INVITATION", "kpi.visibility.invite_only",
            "SOLO_INVITACION", "kpi.visibility.invite_only");

    /** Bundle keys keyed by normalized LLM calibration status. */
    private static final Map<String, String> CALIBRATION_KEYS = Map.of(
            "APPROVED", "cell.calibration.approved",
            "REJECTED", "cell.calibration.rejected",
            "PENDING", "cell.calibration.pending");

    private OrganizationSummaryCellFormatter() {
    }

    /** Formats a single course into ten localized operational columns.
     * @param course course metadata and roster count
     * @param today effective current date in the organization time zone
     * @param texts localized report texts and date formats
     * @return immutable ten-cell row list */
    static List<String> formatRow(final CourseSummaryItemDto course,
                                  final LocalDate today,
                                  final ReportTexts texts) {
        final DateTimeFormatter dayFormat = texts.dateFormatter();
        final DateTimeFormatter shortDayFormat = texts.shortDateFormatter();
        return List.of(
                subjectText(course),
                cohortText(course),
                statusLabel(course.getStatus(), texts),
                courseDates(course.getStartDate(), course.getEndDate(), texts, dayFormat),
                lookupOrTrimmed(course.getModality(), MODALITY_KEYS, texts),
                lookupOrTrimmed(course.getVisibility(), VISIBILITY_KEYS, texts),
                enrollmentWindow(course, today, texts, dayFormat, shortDayFormat),
                enrollmentCapacity(course, texts),
                aiCalibrationLabel(course, texts),
                orDash(course.getGitOrganization()));
    }

    private static String subjectText(final CourseSummaryItemDto course) {
        if (StringUtils.hasText(course.getSubjectName())) {
            return course.getSubjectName().trim();
        }
        return orDash(course.getName());
    }

    private static String cohortText(final CourseSummaryItemDto course) {
        if (StringUtils.hasText(course.getCohortLabel())) {
            return course.getCohortLabel().trim();
        }
        return orDash(course.getCohort());
    }

    private static String statusLabel(final String status,
                                      final ReportTexts texts) {
        if (!StringUtils.hasText(status)) {
            return EM_DASH;
        }
        final String key = STATUS_KEYS.get(upper(status));
        return key != null ? texts.get(key) : EM_DASH;
    }

    private static String lookupOrTrimmed(final String raw,
                                          final Map<String, String> keyMapping,
                                          final ReportTexts texts) {
        if (!StringUtils.hasText(raw)) {
            return EM_DASH;
        }
        final String key = keyMapping.get(upper(raw));
        return key != null ? texts.get(key) : raw.trim();
    }

    private static String courseDates(final LocalDate start,
                                      final LocalDate end,
                                      final ReportTexts texts,
                                      final DateTimeFormatter dayFormat) {
        if (start != null && end != null) {
            return start.format(dayFormat) + " - " + end.format(dayFormat);
        }
        if (start != null) {
            return MessageFormat.format(
                    texts.get("cell.date.from"), start.format(dayFormat));
        }
        if (end != null) {
            return MessageFormat.format(
                    texts.get("cell.date.until"), end.format(dayFormat));
        }
        return EM_DASH;
    }

    private static String enrollmentWindow(final CourseSummaryItemDto course,
                                           final LocalDate today,
                                           final ReportTexts texts,
                                           final DateTimeFormatter dayFormat,
                                           final DateTimeFormatter shortDayFormat) {
        final LocalDate start = course.getEnrollmentStartDate();
        final LocalDate deadline = course.getEnrollmentDeadline();
        if (start == null && deadline == null) {
            return texts.get("kpi.enrollment.none");
        }
        if (deadline != null && today.isAfter(deadline)) {
            return texts.get("cell.enrollment.closed_prefix")
                    + " (" + deadline.format(shortDayFormat) + ")";
        }
        if (start != null && today.isBefore(start)) {
            return texts.get("cell.enrollment.opening_prefix")
                    + start.format(dayFormat);
        }
        if (deadline != null) {
            return texts.get("cell.enrollment.open_prefix")
                    + " (" + texts.get("cell.enrollment.until_word") + " "
                    + deadline.format(shortDayFormat) + ")";
        }
        return texts.get("cell.enrollment.open_prefix")
                + " (" + texts.get("cell.enrollment.from_word") + " "
                + start.format(shortDayFormat) + ")";
    }

    private static String enrollmentCapacity(final CourseSummaryItemDto course,
                                             final ReportTexts texts) {
        final Integer enrolled = course.getEnrolledStudents();
        final Integer max = course.getMaxStudents();
        if (enrolled != null && max != null && max > 0) {
            final long pct = Math.round(enrolled * PERCENT_SCALE / max);
            return enrolled + " / " + max + " (" + pct + "%)";
        }
        if (enrolled != null) {
            return enrolled + " / " + texts.get("cell.capacity.unlimited");
        }
        if (max != null && max > 0) {
            return EM_DASH + " / " + max;
        }
        return EM_DASH;
    }

    private static String aiCalibrationLabel(final CourseSummaryItemDto course,
                                             final ReportTexts texts) {
        if (course.getAiEnabled() == null) {
            return EM_DASH;
        }
        if (!course.getAiEnabled()) {
            return texts.get("cell.ai.disabled");
        }
        final String prefix = texts.get("cell.ai.active_prefix") + " · ";
        final String status = course.getCalibrationStatus();
        if (!StringUtils.hasText(status)) {
            return prefix + texts.get("cell.calibration.uncalibrated");
        }
        final String key = CALIBRATION_KEYS.get(upper(status));
        return prefix + (key != null ? texts.get(key) : status.trim());
    }

    private static String orDash(final String value) {
        return StringUtils.hasText(value) ? value.trim() : EM_DASH;
    }

    private static String upper(final String value) {
        return value.trim().toUpperCase(Locale.ROOT);
    }
}
