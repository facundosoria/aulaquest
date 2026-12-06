package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportDownloadDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportReportMeta;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportTable;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.PdfTableLayout;
import ar.edu.utn.frc.tup.p4.reporting.dtos.kpi.CsatKpiDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.ExportFormat;
import ar.edu.utn.frc.tup.p4.reporting.services.CsatKpiExportService;
import ar.edu.utn.frc.tup.p4.reporting.services.CsatKpiService;
import ar.edu.utn.frc.tup.p4.reporting.services.ExportFileNames;
import ar.edu.utn.frc.tup.p4.reporting.services.ExportFileWriter;
import ar.edu.utn.frc.tup.p4.reporting.services.ExportFileWriters;
import ar.edu.utn.frc.tup.p4.reporting.services.ExportNameResolver;
import ar.edu.utn.frc.tup.p4.reporting.services.access.TenantContext;
import ar.edu.utn.frc.tup.p4.reporting.services.audit.ExportAuditor;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Builds the CSAT KPI files from {@link CsatKpiService}, so the visibility
 * rules (PAR-18, survey closed) and the caller's scope are the screen's.
 * Every export leaves one log line without personal data (who, scope, format).
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class CsatKpiExportServiceImpl implements CsatKpiExportService {

    /** Same timestamp shape as the asynchronous exports. */
    private static final DateTimeFormatter FILE_TS_FORMATTER = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss");

    /** Scope written in the log for a course export; never its id. */
    private static final String COURSE_SCOPE = "course";

    /** Scope written in the log for the platform export. */
    private static final String PLATFORM_SCOPE = "platform";

    /** Readable type for synchronous CSAT exports. */
    private static final String EXPORT_TYPE = "CSAT";

    /** Language of the fixed headers and row labels. */
    private static final String EXPORT_LANGUAGE = "es";

    /** Key of the title and description of the PDF. */
    private static final String REPORT_KEY = "CSAT_KPI";

    /** Widths of the PDF columns: the course and its state need the most room. */
    private static final List<Float> PRINTED_WEIGHTS = List.of(2.6f, 1.7f, 1.1f, 1.1f, 1f, 1f,
            0.8f, 0.8f, 0.8f, 0.8f, 0.8f, 1f, 1f, 1.1f, 0.8f, 1f, 1.15f, 1.15f, 1f);

    /** KPIs with the visibility and scope rules applied. */
    private final CsatKpiService csatKpiService;

    /** Names of the courses, so no identifier reaches a cell. */
    private final ExportNameResolver nameResolver;

    /** Writer of each export format. */
    private final ExportFileWriters fileWriters;

    /** Clock of the generation timestamp in the file name. */
    private final Clock clock;

    /** Commits audit metadata before returning the generated file. */
    private final ExportAuditor exportAuditor;

    /** Builds the cover of the PDF file. */
    private final ExportReportMetaFactory reportMetaFactory;

    /**
     * {@inheritDoc}
     */
    @Override
    public ExportDownloadDto exportCourse(final String courseId, final ExportFormat format) {
        if (courseId == null || courseId.isBlank()) {
            throw new IllegalArgumentException("Course ID must not be null or blank");
        }
        final ExportFileWriter writer = fileWriters.writerFor(format);
        final CsatKpiDto kpi = loggingDenial(COURSE_SCOPE, format, () -> csatKpiService.getCourseKpis(courseId));
        final String name = nameResolver.courseName(courseId).filter(ExportCells::isUsableName).orElse(null);
        final List<List<String>> rows = CsatKpiRows.forCourse(kpi, name);
        final String slug = name == null ? "" : ExportFileNames.slug(name);
        return build(writer, rows, slug, courseId, name == null ? CsatKpiRows.COURSE_FALLBACK : name);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public ExportDownloadDto exportPlatform(final ExportFormat format) {
        final ExportFileWriter writer = fileWriters.writerFor(format);
        final List<CsatKpiDto> kpis = loggingDenial(PLATFORM_SCOPE, format, csatKpiService::getPlatformKpis);
        // One lookup for every course, not one call per row.
        final List<String> courseIds = kpis.stream()
                .map(CsatKpiDto::getCourseId)
                .filter(courseId -> courseId != null && !TenantContext.ALL_COURSES.equals(courseId))
                .distinct()
                .toList();
        final Map<String, String> names = courseIds.isEmpty() ? Map.of() : nameResolver.courseNames(courseIds);
        return build(writer, CsatKpiRows.forPlatform(kpis, names), "", null, CsatKpiRows.PLATFORM_LABEL);
    }

    // Builds and audits the scoped file before exposing its bytes; the PDF
    // gets a cover that says what it covers (scopeLabel).
    private ExportDownloadDto build(final ExportFileWriter writer, final List<List<String>> rows,
                                    final String slug, final String courseId, final String scopeLabel) {
        final boolean printed = writer.format() == ExportFormat.PDF;
        final ExportTable table = new ExportTable(printed ? CsatKpiRows.PRINTED_HEADERS : CsatKpiRows.HEADERS, rows,
                CsatKpiRows.NUMERIC_COLUMNS);
        final byte[] content = writer.write(printed ? table.withMeta(printedReport(scopeLabel)) : table);
        final String timestamp = OffsetDateTime.now(clock).format(FILE_TS_FORMATTER);
        final String scope = courseId == null ? PLATFORM_SCOPE : COURSE_SCOPE;
        exportAuditor.recordSync(EXPORT_TYPE, writer.format(), EXPORT_LANGUAGE, courseId, Map.of("scope", scope));
        log.info("csat_kpi_export actor={} scope={} format={} rows={} outcome=ok",
                actor(), scope, writer.format(), rows.size());
        return ExportDownloadDto.builder()
                .fileName(ExportFileNames.kpiFileName(writer.extension(), slug, timestamp))
                .contentType(writer.contentType())
                .content(content)
                .build();
    }

    // The cover of the PDF and its readable table: the state of each row in color.
    private ExportReportMeta printedReport(final String scopeLabel) {
        final ReportTexts texts = ReportTexts.of(EXPORT_LANGUAGE);
        final PdfTableLayout layout = PdfTableLayout.readableLayout()
                .withColumnWeights(PRINTED_WEIGHTS)
                .withNumericColumns(CsatKpiRows.NUMERIC_COLUMNS)
                .withTones(Map.of(CsatKpiRows.AVAILABLE, PdfTableLayout.CellTone.POSITIVE,
                        CsatKpiRows.INSUFFICIENT_SAMPLE, PdfTableLayout.CellTone.WARNING,
                        CsatKpiRows.AFTER_COURSE_CLOSE, PdfTableLayout.CellTone.MUTED,
                        CsatKpiRows.NO_DATA, PdfTableLayout.CellTone.MUTED));
        return reportMetaFactory.buildOnRequest(REPORT_KEY,
                List.of(new ExportReportMeta.Item(texts.get("label.scope"), scopeLabel)), layout);
    }

    // The KPI service decides the scope; a denial is logged, then rethrown so
    // the caller gets the same 403 as the JSON endpoint.
    private <T> T loggingDenial(final String scope, final ExportFormat format, final Supplier<T> read) {
        try {
            return read.get();
        } catch (AccessDeniedException ex) {
            log.info("csat_kpi_export actor={} scope={} format={} rows=0 outcome=denied", actor(), scope, format);
            throw ex;
        }
    }

    private static String actor() {
        final Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication == null ? "anonymous" : authentication.getName();
    }
}
