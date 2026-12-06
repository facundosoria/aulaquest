package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.administration.dtos.gitintegration.GitIntegrationResponseDto;
import ar.edu.utn.frc.tup.p4.administration.services.GitIntegrationService;
import ar.edu.utn.frc.tup.p4.administration.services.GlobalParameterService;
import ar.edu.utn.frc.tup.p4.administration.services.SystemSettingService;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.CourseSummaryItemDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportReportMeta;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.OrganizationSummaryFiltersDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.organization.OrganizationReportProfile;
import ar.edu.utn.frc.tup.p4.reporting.repositories.CohortRosterRepository;
import ar.edu.utn.frc.tup.p4.reporting.services.OrganizationNamePort;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.experimental.Accessors;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Loads institutional metadata and roster counts for ORGANIZATION_SUMMARY
 * exports and enriches cover KPIs cleanly when Day-0 metrics are absent.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OrganizationSummaryReportAssembler {

    /** Unbroken token threshold over which PDF cells wrap identifiers. */
    private static final int WRAP_TOKENS_AT = 23;

    /** Relative column percentages for the ten-column inventory table. */
    private static final List<Float> COLUMN_WIDTHS = List.of(
            19f, 9.5f, 6.5f, 10.5f, 7.5f, 7.5f, 10f, 10.5f, 9.5f, 9.5f);

    /** Port resolving organization display name and slug from T01. */
    private final OrganizationNamePort organizationNamePort;

    /** Service reading PAR-26 allowed institutional email domains. */
    private final GlobalParameterService globalParameterService;

    /** Service reading SYS-02 organization time zone configuration. */
    private final SystemSettingService systemSettingService;

    /** Service reading T05 Git provider integration status. */
    private final GitIntegrationService gitIntegrationService;

    /** Repository counting distinct enrolled students in cohort_roster. */
    private final CohortRosterRepository cohortRosterRepository;

    /** Queries external T01/PAR-26/SYS-02/T05 sources cleanly.
     * @param organizationId target organization identifier
     * @return resilient snapshot containing available fields */
    public ExternalContext loadExternalContext(final UUID organizationId) {
        if (organizationId == null) {
            return new ExternalContext(null, List.of(), null, null);
        }
        return new ExternalContext(
                OrganizationSummaryExternalLoader.safeProfile(
                        organizationNamePort, organizationId),
                OrganizationSummaryExternalLoader.safeDomains(
                        globalParameterService, organizationId),
                OrganizationSummaryExternalLoader.safeTimezone(
                        systemSettingService, organizationId),
                OrganizationSummaryExternalLoader.safeGitIntegration(
                        gitIntegrationService, organizationId));
    }

    /**
     * Counts distinct students per course in {@code cohort_roster} without
     * filtering by status.
     *
     * @param organizationId target organization identifier
     * @param courses selected courses in the export period
     * @return map keyed by course ID to distinct student count
     */
    public Map<String, Integer> countEnrolledByCourse(
            final UUID organizationId,
            final List<CourseSummaryItemDto> courses) {
        if (organizationId == null || courses == null || courses.isEmpty()) {
            return Map.of();
        }
        final List<String> courseIds = courses.stream()
                .filter(Objects::nonNull)
                .map(CourseSummaryItemDto::getId)
                .filter(id -> id != null && !id.isBlank())
                .distinct()
                .toList();
        if (courseIds.isEmpty()) {
            return Map.of();
        }
        final List<Object[]> rows = cohortRosterRepository
                .countStudentsByOrganizationAndCourseIds(
                        organizationId, courseIds);
        return toCountMap(rows);
    }

    /**
     * Merges queried roster counts, leaving absent or failed entries null.
     * @param courses selected courses
     * @param enrolledByCourse roster counts by course ID
     * @param rosterAvailable whether the roster query succeeded
     * @return immutable list with authoritative roster counts */
    public List<CourseSummaryItemDto> mergeEnrollment(
            final List<CourseSummaryItemDto> courses,
            final Map<String, Integer> enrolledByCourse,
            final boolean rosterAvailable) {
        if (courses == null || courses.isEmpty()) {
            return List.of();
        }
        final Map<String, Integer> safeMap = enrolledByCourse != null
                ? enrolledByCourse : Map.of();
        final List<CourseSummaryItemDto> merged = new ArrayList<>(courses.size());
        for (final CourseSummaryItemDto course : courses) {
            if (course == null) {
                continue;
            }
            final Integer count = rosterAvailable ? safeMap.get(course.getId()) : null;
            merged.add(course.toBuilder().enrolledStudents(count).build());
        }
        return List.copyOf(merged);
    }

    /** Resolves SYS-02 organization time zone or falls back to Cordoba.
     * @param context loaded external context
     * @return valid {@link ZoneId} for dates and timestamps */
    public ZoneId resolveZone(final ExternalContext context) {
        if (context == null || context.timezone() == null
                || context.timezone().isBlank()) {
            return OrganizationSummaryRows.ZONE;
        }
        try {
            return ZoneId.of(context.timezone().trim());
        } catch (DateTimeException invalidZone) {
            log.warn("Invalid SYS-02 time zone '{}', using default {}",
                    context.timezone(), OrganizationSummaryRows.ZONE);
            return OrganizationSummaryRows.ZONE;
        }
    }

    /**
     * Enriches cover subtitle, 2x4 KPIs and PDF column widths.
     * @param baseMeta initial report metadata created by factory
     * @param selectedSummary period and selected courses with roster counts
     * @param context external metadata snapshot
     * @param generatedAt generation timestamp
     * @return enriched immutable {@link ExportReportMeta}
     */
    public ExportReportMeta enrichMeta(
            final ExportReportMeta baseMeta,
            final OrganizationSummaryFiltersDto selectedSummary,
            final ExternalContext context,
            final OffsetDateTime generatedAt) {
        final ExportReportMeta safeBase = Objects.requireNonNull(
                baseMeta, "baseMeta must not be null");
        final List<CourseSummaryItemDto> safeCourses = selectedSummary != null
                && selectedSummary.getCourses() != null
                ? selectedSummary.getCourses() : List.of();
        final ReportTexts texts = ReportTexts.of(safeBase.language());
        final ZoneId zone = resolveZone(context);
        final OffsetDateTime baseTime = generatedAt != null
                ? generatedAt : OffsetDateTime.now(ZoneOffset.UTC);
        final LocalDate today = baseTime.atZoneSameInstant(zone).toLocalDate();
        final String formattedTime = baseTime.atZoneSameInstant(zone)
                .format(texts.dateTimeFormatter());

        final String subtitle = OrganizationSummaryKpiFormatter.buildSubtitle(
                context, texts, zone, baseTime);
        final List<ExportReportMeta.Item> primary =
                OrganizationSummaryKpiFormatter.buildPrimaryCards(
                        selectedSummary, safeCourses, texts);
        final List<ExportReportMeta.Item> secondary =
                OrganizationSummarySecondaryKpis.buildSecondaryCards(
                        safeCourses, context, texts, today);
        return safeBase
                .withGeneratedAt(formattedTime)
                .withInfo(primary)
                .withSubtitle(subtitle)
                .withSecondaryInfo(secondary)
                .withTableFormatting(COLUMN_WIDTHS, WRAP_TOKENS_AT, true)
                .withWatermark(true);
    }

    private static Map<String, Integer> toCountMap(final List<Object[]> rows) {
        if (rows == null || rows.isEmpty()) {
            return Map.of();
        }
        final Map<String, Integer> counts = new LinkedHashMap<>();
        for (final Object[] row : rows) {
            if (row != null && row.length >= 2 && row[0] != null
                    && row[1] instanceof Number number) {
                counts.put(String.valueOf(row[0]),
                        Math.toIntExact(number.longValue()));
            }
        }
        return Map.copyOf(counts);
    }

    /** External institutional context resolved once per report job. */
    @Getter
    @Accessors(fluent = true)
    @AllArgsConstructor
    public static final class ExternalContext {

        /** Organization identity profile from T01, or null. */
        private final OrganizationReportProfile profile;

        /** Institutional email domains allowed by PAR-26. */
        private final List<String> domains;

        /** Time zone configured in SYS-02, or null. */
        private final String timezone;

        /** Git integration status from T05, or null. */
        private final GitIntegrationResponseDto gitIntegration;
    }
}
