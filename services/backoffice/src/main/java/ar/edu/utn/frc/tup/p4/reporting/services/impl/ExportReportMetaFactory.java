package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.administration.services.AuditHistoryFilter;
import ar.edu.utn.frc.tup.p4.administration.services.SystemSettingService;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportReportMeta;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportTable;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.PdfTableLayout;
import ar.edu.utn.frc.tup.p4.configs.OrganizationContext;
import ar.edu.utn.frc.tup.p4.reporting.configs.CourseVerificationMode;
import ar.edu.utn.frc.tup.p4.reporting.configs.OrganizationSummaryProperties;
import ar.edu.utn.frc.tup.p4.reporting.entities.ExportJob;
import ar.edu.utn.frc.tup.p4.reporting.entities.ExportType;
import ar.edu.utn.frc.tup.p4.reporting.services.ExportNameResolver;
import ar.edu.utn.frc.tup.p4.reporting.services.OrganizationNamePort;
import ar.edu.utn.frc.tup.p4.reporting.services.dynamic.engine.ReportEngineProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Builds what a report says about itself for its file: title, a sentence
 * on what it holds, the organization logo and the facts of the run (date,
 * students, course). Each report type has its own wording.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ExportReportMetaFactory {

    /** Tells how a course is called. */
    private final ExportNameResolver nameResolver;

    /** Reads the organization logo (SYS-07). */
    private final SystemSettingService systemSettingService;

    /** Tells the name of the organization (T01). */
    private final OrganizationNamePort organizationNamePort;

    /** Time zone of the report engine, used to write the date. */
    private final ReportEngineProperties engineProperties;

    /** Tells whether the courses of an organization summary were verified. */
    private final OrganizationSummaryProperties summaryProperties;

    /**
     * Reads the name and the logo of the organization of a job, before
     * the RLS read opens: the logo is in another schema, the name in T01.
     * A part that cannot be read is left out, never failing the report.
     * @param job export job that runs the report
     * @return the organization; each part is null when unknown
     */
    public ExportReportMeta.Organization findOrganization(
            final ExportJob job) {
        return new ExportReportMeta.Organization(nameOf(job.getOrganizationId(), job.getId()),
                logoOf(job.getOrganizationId(), job.getId()));
    }

    /**
     * The cover of a file exported on request (CSAT, parameters), in Spanish.
     * @param reportKey key of the title and description of the report
     * @param facts facts of the run after the generation date
     * @param layout layout of the PDF table
     * @return the information the file shows around its table
     */
    public ExportReportMeta buildOnRequest(final String reportKey,
                                           final List<ExportReportMeta.Item> facts,
                                           final PdfTableLayout layout) {
        return buildOnRequest(reportKey, facts, layout, ReportTexts.DEFAULT_LANGUAGE);
    }

    /**
     * The cover of a file exported on request, in the given language.
     * @param reportKey key of the title and description of the report
     * @param facts facts of the run after the generation date
     * @param layout layout of the PDF table
     * @param language es, en or pt; anything else gives Spanish
     * @return the information the file shows around its table
     */
    public ExportReportMeta buildOnRequest(final String reportKey,
                                           final List<ExportReportMeta.Item> facts,
                                           final PdfTableLayout layout,
                                           final String language) {
        final ReportTexts texts = ReportTexts.of(language);
        final UUID organizationId = OrganizationContext.currentOrganizationId().orElse(null);
        final ExportReportMeta.Organization organization = organizationId == null
                ? ExportReportMeta.Organization.NONE
                : new ExportReportMeta.Organization(nameOf(organizationId, null), logoOf(organizationId, null));
        final String generated = ExportCells.formatDateTime(OffsetDateTime.now(),
                engineProperties.getZoneId());
        final List<ExportReportMeta.Item> info = new ArrayList<>();
        info.add(new ExportReportMeta.Item(texts.get("label.generated_at"), generated));
        info.addAll(facts);
        return new ExportReportMeta(texts.get("title", reportKey), texts.get("description", reportKey),
                organization, generated, info)
                .withSheet(texts.get("sheet", reportKey), "")
                .withLanguage(ReportTexts.normalize(language))
                .withTableLayout(layout);
    }

    /**
     * Builds the title, description, organization and facts of a report.
     * @param job export job that runs the report
     * @param generatedAt instant the file is generated
     * @param rowCount number of rows the report holds
     * @param organization as {@link #findOrganization} read it
     * @return the information the file shows around its table
     */
    public ExportReportMeta build(final ExportJob job,
                                  final OffsetDateTime generatedAt,
                                  final int rowCount,
                                  final ExportReportMeta.Organization organization) {
        final ExportType type = job.getExportType();
        final ReportTexts texts = ReportTexts.of(job.getLanguage());
        final String generated = ExportCells.formatDateTime(generatedAt,
                engineProperties.getZoneId());
        final List<ExportReportMeta.Item> info = new ArrayList<>();
        info.add(new ExportReportMeta.Item(
                texts.get("label.generated_at"), generated));
        info.addAll(subjectItems(texts, type, job, rowCount));
        return new ExportReportMeta(texts.get("title", type.name()),
                texts.get("description", type.name()), organization,
                generated, info)
                .withSheet(texts.get("sheet", type.name()), noteOf(texts, type))
                .withLanguage(ReportTexts.normalize(job.getLanguage()));
    }

    // The cover of a report whose rows are already read, plus the layout of
    // its PDF table and a summary of its rows. The organization summary
    // keeps its own layout.
    final ExportReportMeta build(final ExportJob job,
                                  final OffsetDateTime generatedAt,
                                  final ExportTable table,
                                  final ExportReportMeta.Organization organization,
                                  final AuditHistoryFilter auditFilter) {
        final ExportReportMeta meta = build(job, generatedAt, table.rows().size(), organization);
        final ReportTexts texts = ReportTexts.of(job.getLanguage());
        final boolean singleCourse = job.getCourseId() != null;
        return switch (job.getExportType()) {
            case COHORT_SUMMARY, TEACHER_PANEL ->
                    ReportTableDecorations.students(meta, table, texts, false, singleCourse);
            case STUDENTS_AT_RISK -> ReportTableDecorations.students(meta, table, texts, true, singleCourse);
            case PARAMETERS_AUDIT -> ReportTableDecorations.audit(meta, table, texts, auditFilter,
                    engineProperties.getZoneId(), filteredCourseName(auditFilter));
            case DYNAMIC_METRICS, AI_CONSUMPTION_METRICS -> ReportTableDecorations.generic(meta, table);
            case ORGANIZATION_SUMMARY -> meta;
        };
    }

    private String filteredCourseName(final AuditHistoryFilter filter) {
        if (filter == null || filter.courseId() == null) {
            return null;
        }
        try {
            return nameResolver.courseName(filter.courseId().toString())
                    .filter(ExportCells::isUsableName).orElse(null);
        } catch (RuntimeException unreadable) {
            log.warn("Could not read the name of the course of an audit export filter", unreadable);
            return null;
        }
    }

    private String logoOf(final UUID organizationId, final UUID jobId) {
        try {
            return systemSettingService
                    .findOrganizationLogo(organizationId)
                    .map(logo -> ReportLogoPng.toPngDataUrl(
                            logo, organizationId))
                    .or(() -> organizationNamePort.logoDataUrl(
                            organizationId))
                    .orElse(null);
        } catch (RuntimeException unreadable) {
            log.warn("Could not read the logo for export job {}",
                    jobId, unreadable);
            return null;
        }
    }

    private String nameOf(final UUID organizationId, final UUID jobId) {
        try {
            return organizationNamePort
                    .displayName(organizationId).orElse(null);
        } catch (RuntimeException unreadable) {
            log.warn("Could not read the name for export job {}",
                    jobId, unreadable);
            return null;
        }
    }

    // The facts that depend on what the report lists: students or records.
    private List<ExportReportMeta.Item> subjectItems(final ReportTexts texts,
                                                     final ExportType type,
                                                     final ExportJob job,
                                                     final int rowCount) {
        final String count = String.valueOf(rowCount);
        return switch (type) {
            case COHORT_SUMMARY, TEACHER_PANEL -> List.of(
                    new ExportReportMeta.Item(
                            texts.get("label.total_students"), count),
                    courseItem(texts, job));
            case STUDENTS_AT_RISK -> List.of(
                    new ExportReportMeta.Item(
                            texts.get("label.students_at_risk"), count),
                    courseItem(texts, job));
            case DYNAMIC_METRICS -> List.of(
                    new ExportReportMeta.Item(
                            texts.get("label.records"), count),
                    courseItem(texts, job));
            case PARAMETERS_AUDIT, AI_CONSUMPTION_METRICS -> List.of(
                    new ExportReportMeta.Item(
                            texts.get("label.records"), count));
            case ORGANIZATION_SUMMARY -> List.of(
                    new ExportReportMeta.Item(
                            texts.get("label.courses"), count));
        };
    }

    private ExportReportMeta.Item courseItem(final ReportTexts texts,
                                             final ExportJob job) {
        final String courseId = job.getCourseId();
        final String label = texts.get("label.course");
        if (courseId == null) {
            return new ExportReportMeta.Item(label, texts.get(
                    job.getOrganizationId() == null
                            ? "course.whole_platform"
                            : "course.whole_organization"));
        }
        final String name = nameResolver.courseName(courseId)
                .filter(ExportCells::isUsableName)
                .orElse(texts.get("course.fallback"));
        return new ExportReportMeta.Item(label, name);
    }

    // The note under the table of a spreadsheet, "Label: text", or empty.
    private String noteOf(final ReportTexts texts,
                                 final ExportType type) {
        return switch (type) {
            case COHORT_SUMMARY, TEACHER_PANEL, STUDENTS_AT_RISK ->
                    texts.get("note.risk");
            // Verified courses need no warning; only the mode off keeps it.
            case ORGANIZATION_SUMMARY -> summaryProperties.getCourseVerification()
                    == CourseVerificationMode.OFF ? texts.get("note.organization_summary") : "";
            case PARAMETERS_AUDIT, DYNAMIC_METRICS,
                 AI_CONSUMPTION_METRICS -> "";
        };
    }
}
