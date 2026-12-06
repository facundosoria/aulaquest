package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.administration.dtos.gitintegration.GitIntegrationResponseDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.CourseSummaryItemDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportReportMeta;
import ar.edu.utn.frc.tup.p4.reporting.services.impl.OrganizationSummaryReportAssembler.ExternalContext;
import org.springframework.util.StringUtils;

import java.text.MessageFormat;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Formats the second row of Day-0/Day-1 KPI cards for
 * ORGANIZATION_SUMMARY exports (capacity, windows, AI and Git).
 */
final class OrganizationSummarySecondaryKpis {

    /** Em dash shown when no metric data is available. */
    private static final String EM_DASH = "—";

    /** Bullet separator between non-zero counters inside a card. */
    private static final String PART_SEPARATOR = " · ";

    /** Percentage scale multiplier for capacity utilization. */
    private static final double PERCENT_SCALE = 100.0d;

    /** Status constant indicating an approved LLM calibration. */
    private static final String STATUS_APPROVED = "APPROVED";

    /** Status constant indicating an active Git integration. */
    private static final String STATUS_ACTIVE = "ACTIVE";

    /** Default Git provider display prefix when provider name is absent. */
    private static final String DEFAULT_GIT_PROVIDER = "GIT";

    private OrganizationSummarySecondaryKpis() {
    }

    /** Builds the four secondary KPI cards for capacity, windows, AI, Git.
     * @param courses selected courses with roster counts merged
     * @param context external institutional snapshot
     * @param texts localized report labels
     * @param today effective local date in organization time zone
     * @return immutable list of four secondary KPI items */
    static List<ExportReportMeta.Item> buildSecondaryCards(
            final List<CourseSummaryItemDto> courses,
            final ExternalContext context,
            final ReportTexts texts,
            final LocalDate today) {
        final GitIntegrationResponseDto git = context != null
                ? context.gitIntegration() : null;
        return List.of(
                new ExportReportMeta.Item(
                        texts.get("kpi.enrollment_capacity"),
                        formatEnrollmentCapacity(courses)),
                new ExportReportMeta.Item(
                        texts.get("kpi.enrollment_window"),
                        formatEnrollmentWindows(courses, texts, today)),
                new ExportReportMeta.Item(
                        texts.get("kpi.ai_calibration"),
                        formatAiCalibration(courses, texts)),
                new ExportReportMeta.Item(
                        texts.get("kpi.git_integration"),
                        formatGitIntegration(git, texts)));
    }

    private static String formatEnrollmentCapacity(
            final List<CourseSummaryItemDto> courses) {
        long totalEnrolled = 0L;
        long totalMax = 0L;
        boolean hasEnrolled = false;
        for (final CourseSummaryItemDto course : courses) {
            if (course.getEnrolledStudents() != null) {
                hasEnrolled = true;
                totalEnrolled += Math.max(course.getEnrolledStudents(), 0);
            }
            if (course.getMaxStudents() != null && course.getMaxStudents() > 0) {
                totalMax += course.getMaxStudents();
            }
        }
        if (totalMax > 0) {
            if (!hasEnrolled) {
                return EM_DASH + " / " + totalMax;
            }
            final long pct = Math.round(
                    totalEnrolled * PERCENT_SCALE / totalMax);
            return totalEnrolled + " / " + totalMax + " (" + pct + "%)";
        }
        return hasEnrolled ? totalEnrolled + " / " + EM_DASH : EM_DASH;
    }

    private static String formatEnrollmentWindows(
            final List<CourseSummaryItemDto> courses,
            final ReportTexts texts,
            final LocalDate today) {
        if (courses.isEmpty()) {
            return EM_DASH;
        }
        int open = 0;
        int upcoming = 0;
        int closed = 0;
        for (final CourseSummaryItemDto course : courses) {
            final LocalDate start = course.getEnrollmentStartDate();
            final LocalDate deadline = course.getEnrollmentDeadline();
            if (start == null && deadline == null) {
                continue;
            }
            if (deadline != null && today.isAfter(deadline)) {
                closed++;
            } else if (start != null && today.isBefore(start)) {
                upcoming++;
            } else {
                open++;
            }
        }
        final List<String> parts = new ArrayList<>();
        appendBucket(parts, open, texts.get("kpi.enrollment.open"));
        appendBucket(parts, upcoming, texts.get("kpi.enrollment.upcoming"));
        appendBucket(parts, closed, texts.get("kpi.enrollment.closed"));
        return parts.isEmpty()
                ? texts.get("kpi.enrollment.none")
                : String.join(PART_SEPARATOR, parts);
    }

    private static String formatAiCalibration(
            final List<CourseSummaryItemDto> courses,
            final ReportTexts texts) {
        if (courses.isEmpty()) {
            return EM_DASH;
        }
        int aiCount = 0;
        int calibratedCount = 0;
        for (final CourseSummaryItemDto course : courses) {
            if (Boolean.TRUE.equals(course.getAiEnabled())) {
                aiCount++;
                if (STATUS_APPROVED.equalsIgnoreCase(
                        trim(course.getCalibrationStatus()))) {
                    calibratedCount++;
                }
            }
        }
        return MessageFormat.format(
                texts.get("kpi.ai_calibration_value"),
                aiCount, courses.size(), calibratedCount);
    }

    private static String formatGitIntegration(
            final GitIntegrationResponseDto git,
            final ReportTexts texts) {
        if (git == null) {
            return texts.get("kpi.git_not_configured");
        }
        final boolean hasOrg = StringUtils.hasText(git.getOrganization());
        final boolean hasProvider = StringUtils.hasText(git.getProvider());
        if (!hasOrg && !hasProvider) {
            return texts.get("kpi.git_not_configured");
        }
        final String status = upper(git.getStatus());
        final boolean isActive = STATUS_ACTIVE.equals(status)
                || (status.isEmpty() && Objects.equals(git.isEnabled(), true));
        final String stateLabel = isActive
                ? texts.get("kpi.git_active")
                : texts.get("kpi.git_inactive");
        final String prefix = hasProvider
                ? upper(git.getProvider()) : DEFAULT_GIT_PROVIDER;
        if (hasOrg) {
            return prefix + ": " + git.getOrganization().trim()
                    + " (" + stateLabel + ")";
        }
        return prefix + " (" + stateLabel + ")";
    }

    private static void appendBucket(final List<String> parts,
                                     final int count,
                                     final String label) {
        if (count > 0) {
            parts.add(count + " " + label);
        }
    }

    private static String trim(final String value) {
        return value == null ? "" : value.trim();
    }

    private static String upper(final String value) {
        return value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
    }
}
