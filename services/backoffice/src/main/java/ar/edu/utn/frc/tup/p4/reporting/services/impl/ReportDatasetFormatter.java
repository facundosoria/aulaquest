package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.administration.services.AuditHistoryFilter;
import ar.edu.utn.frc.tup.p4.reporting.dtos.StudentActivitySummaryDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportConfigDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportTable;
import ar.edu.utn.frc.tup.p4.reporting.entities.ExportType;
import ar.edu.utn.frc.tup.p4.reporting.entities.RiskLevel;
import ar.edu.utn.frc.tup.p4.reporting.services.CohortSummaryQuery;
import ar.edu.utn.frc.tup.p4.reporting.services.ExportFileNames;
import ar.edu.utn.frc.tup.p4.reporting.services.ExportNameResolver;
import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportScope;
import ar.edu.utn.frc.tup.p4.reporting.services.dynamic.engine.ReportEngineProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.UUID;
import java.util.Map;
import java.util.Set;

/**
 * Helper component that formats datasets into tabular rows.
 */
@Component
@RequiredArgsConstructor
public class ReportDatasetFormatter {

    /** Why the AI consumption export cannot be built yet. */
    static final String AI_NOT_AVAILABLE =
            "AI_CONSUMPTION_METRICS export is not available yet: AI consumption data from T07 is not integrated";

    /** Why DYNAMIC_METRICS has no rows by type. */
    static final String DYNAMIC_NEEDS_DEFINITION =
            "DYNAMIC_METRICS export is built from its report definition: use getDynamicTable";

    /** Query service for cohort and student summaries. */
    private final CohortSummaryQuery cohortSummaryQuery;

    /** Limits, defaults and time zone of the report engine. */
    private final ReportEngineProperties engineProperties;

    /** Tells how the students and the courses are called. */
    private final ExportNameResolver nameResolver;

    /** Builds the rows of the parameters audit export. */
    private final ParameterAuditRows parameterAuditRows;

    /** Builds the table of the dynamic metrics export from the dynamic report engine. */
    private final DynamicReportRows dynamicReportRows;

    /**
     * Resolves headers for the requested export type. The dynamic metrics
     * export has none by type: its columns depend on its definition.
     *
     * @param type export type
     * @return list of column headers
     */
    public List<String> getHeaders(final ExportType type) {
        return getHeaders(type, ReportTexts.DEFAULT_LANGUAGE);
    }

    /**
     * Resolves headers for the requested export type, in the language of the report.
     *
     * @param type export type
     * @param language es, en or pt; anything else gives Spanish
     * @return list of column headers
     */
    public List<String> getHeaders(final ExportType type, final String language) {
        if (type == null) {
            return List.of();
        }
        final ReportTexts texts = ReportTexts.of(language);
        return switch (type) {
            case COHORT_SUMMARY, TEACHER_PANEL -> StudentRows.headers(texts, false);
            case STUDENTS_AT_RISK -> StudentRows.headers(texts, true);
            case PARAMETERS_AUDIT -> ParameterAuditRows.headersIn(texts);
            case AI_CONSUMPTION_METRICS, DYNAMIC_METRICS -> List.of();
            case ORGANIZATION_SUMMARY -> OrganizationSummaryRows.HEADERS;
        };
    }

    /**
     * Builds the table of a dynamic metrics export by running its report, in the
     * read-only transaction the scope was applied to.
     * @param definition definition stored by the export, with its period resolved
     * @param scope data the job may read, already applied to the transaction
     * @param minimumSample minimum people a survey needs to show (PAR-18)
     * @return the headers, the rows and the columns that hold numbers
     */
    public ExportTable getDynamicTable(final ReportConfigDto definition, final ReportScope scope,
                                       final int minimumSample) {
        return dynamicReportRows.build(definition, scope, minimumSample);
    }

    /**
     * Gives the course name as a fragment of a file name.
     *
     * @param courseId course identifier, or null for a platform export
     * @return the slug of the course name, or empty when the name is unknown
     */
    public String getCourseFileLabel(final String courseId) {
        if (courseId == null) {
            return "";
        }
        return nameResolver.courseName(courseId)
                .filter(ExportCells::isUsableName)
                .map(ExportFileNames::slug)
                .orElse("");
    }

    // The filters only apply to PARAMETERS_AUDIT.
    /**
     * @param type export type
     * @param courseId optional course identifier
     * @param generatedAt generation instant
     * @param auditFilter filters of a PARAMETERS_AUDIT export
     * @param organizationId organization of the job
     * @return the data rows of the export type, scope and organization
     */
    public List<List<String>> getRows(final ExportType type, final String courseId, final OffsetDateTime generatedAt,
                                      final AuditHistoryFilter auditFilter, final UUID organizationId) {
        return getRows(type, courseId, generatedAt, auditFilter, null, organizationId);
    }

    // Builds rows with the persisted audit ordering (same package only).
    final List<List<String>> getRows(final ExportType type, final String courseId,
            final OffsetDateTime generatedAt, final AuditHistoryFilter auditFilter, final String auditSort, final UUID organizationId) {
        return getRows(type, courseId, generatedAt, auditFilter, auditSort, organizationId,
                ReportTexts.DEFAULT_LANGUAGE);
    }

    // Rows in the persisted audit order and the report language (package).
    final List<List<String>> getRows(final ExportType type, final String courseId,
            final OffsetDateTime generatedAt, final AuditHistoryFilter auditFilter, final String auditSort,
            final UUID organizationId, final String language) {
        if (type == null) {
            return List.of();
        }
        final ReportTexts texts = ReportTexts.of(language);
        return switch (type) {
            case COHORT_SUMMARY, TEACHER_PANEL -> buildCohortRows(courseId, false, organizationId, texts);
            case STUDENTS_AT_RISK -> buildCohortRows(courseId, true, organizationId, texts);
            case PARAMETERS_AUDIT -> parameterAuditRows.build(auditFilter, auditSort, organizationId, language);
            case AI_CONSUMPTION_METRICS -> throw new UnsupportedOperationException(AI_NOT_AVAILABLE);
            case DYNAMIC_METRICS -> throw new UnsupportedOperationException(DYNAMIC_NEEDS_DEFINITION);
            case ORGANIZATION_SUMMARY -> throw new UnsupportedOperationException(
                    "ORGANIZATION_SUMMARY rows come from the job filters, not from the reporting read model");
        };
    }

    private List<List<String>> buildCohortRows(final String courseId, final boolean onlyAtRisk,
                                               final UUID organizationId, final ReportTexts texts) {
        final List<List<String>> rows = new ArrayList<>();
        if (courseId == null) {
            return rows;
        }
        final List<StudentActivitySummaryDto> summaries = cohortSummaryQuery.getCohortSummary(courseId);
        if (summaries == null) {
            return rows;
        }
        final Map<String, String> studentNames = lookUpStudentNames(summaries, organizationId);
        final Map<String, String> courseLabels = new HashMap<>();
        int position = 1;
        for (StudentActivitySummaryDto s : summaries) {
            if (onlyAtRisk && s.getRiskLevel() != RiskLevel.RED && s.getRiskLevel() != RiskLevel.YELLOW) {
                position++;
                continue;
            }
            final String summaryCourse = s.getCourseId() != null ? s.getCourseId() : courseId;
            final String student = studentLabel(s.getStudentId(), studentNames, position, texts);
            final String course = courseLabels.computeIfAbsent(summaryCourse, id -> courseLabel(id, texts));
            rows.add(onlyAtRisk
                    ? StudentRows.riskRow(s, student, course, engineProperties.getZoneId(), texts)
                    : StudentRows.activityRow(s, student, course, engineProperties.getZoneId(), texts));
            position++;
        }
        return rows;
    }

    private Map<String, String> lookUpStudentNames(final List<StudentActivitySummaryDto> summaries,
                                                   final UUID organizationId) {
        final Set<String> studentIds = new LinkedHashSet<>();
        for (StudentActivitySummaryDto s : summaries) {
            if (s.getStudentId() != null) {
                studentIds.add(s.getStudentId());
            }
        }
        if (studentIds.isEmpty()) {
            return Map.of();
        }
        final Map<String, String> names = nameResolver.studentNames(studentIds, organizationId);
        return names != null ? names : Map.of();
    }

    private static String studentLabel(final String studentId, final Map<String, String> names,
                                       final int position, final ReportTexts texts) {
        final String name = studentId != null ? names.get(studentId) : null;
        return ExportCells.isUsableName(name) ? name : texts.format("student.fallback", String.valueOf(position));
    }

    private String courseLabel(final String courseId, final ReportTexts texts) {
        return nameResolver.courseName(courseId)
                .filter(ExportCells::isUsableName)
                .orElse(texts.get("course.fallback"));
    }
}
