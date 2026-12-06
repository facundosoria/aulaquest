package ar.edu.utn.frc.tup.p4.administration.services.impl;

import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ParameterExportType;
import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ParameterResponseDto;
import ar.edu.utn.frc.tup.p4.administration.services.GlobalParameterService;
import ar.edu.utn.frc.tup.p4.administration.services.ParameterExportService;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportDownloadDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportReportMeta;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportTable;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.PdfTableLayout;
import ar.edu.utn.frc.tup.p4.reporting.entities.ExportFormat;
import ar.edu.utn.frc.tup.p4.reporting.services.ExportFileWriter;
import ar.edu.utn.frc.tup.p4.reporting.services.ExportFileWriters;
import ar.edu.utn.frc.tup.p4.reporting.services.audit.ExportAuditor;
import ar.edu.utn.frc.tup.p4.reporting.services.impl.AuditCellTexts;
import ar.edu.utn.frc.tup.p4.reporting.services.impl.ExportReportMetaFactory;
import ar.edu.utn.frc.tup.p4.reporting.services.impl.ReportTexts;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;

/**
 * Builds the parameters files from {@link GlobalParameterService#findAll()},
 * so the file holds what the catalog lists for the caller's organization.
 * Every export leaves one log line without personal data (who, tab, format).
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class ParameterExportServiceImpl implements ParameterExportService {

    /** Same timestamp shape as the asynchronous exports. */
    private static final DateTimeFormatter FILE_TS_FORMATTER = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss");

    /** Start of every file name. */
    private static final String FILE_PREFIX = "export_parameters_";

    /** Readable type for synchronous parameter exports. */
    private static final String EXPORT_TYPE = "PARAMETERS";

    /** Language of the fixed headers and row labels. */
    private static final String EXPORT_LANGUAGE = "es";

    /** Start of the title key of the PDF: PARAMETERS_SYSTEM or PARAMETERS_COURSE. */
    private static final String REPORT_PREFIX = "PARAMETERS_";

    /** Widths of the PDF columns: the description and the value need the most room. */
    private static final List<Float> PRINTED_WEIGHTS = List.of(0.9f, 1.8f, 3.2f, 2.4f, 0.9f, 0.9f, 1.4f, 1.3f);

    /** Catalog of the caller's organization, or of the platform. */
    private final GlobalParameterService parameterService;

    /** Writes the values that are not plain text. */
    private final ObjectMapper objectMapper;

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
    public ExportDownloadDto export(final ParameterExportType type, final ExportFormat format) {
        if (type == null) {
            throw new IllegalArgumentException("Parameter type must not be null");
        }
        final ExportFileWriter writer = fileWriters.writerFor(format);
        final List<ParameterResponseDto> parameters = parameterService.findAll().stream()
                .filter(parameter -> type.includes(parameter.getParameterType()))
                .toList();
        final boolean printed = writer.format() == ExportFormat.PDF;
        final List<List<String>> rows = printed
                ? ParameterExportRows.of(parameters, readableValues()::value)
                : ParameterExportRows.of(parameters, objectMapper);
        final ExportTable table = new ExportTable(ParameterExportRows.HEADERS, rows,
                ParameterExportRows.NUMERIC_COLUMNS);
        final byte[] content = writer.write(printed ? table.withMeta(printedReport(type, rows.size())) : table);
        final String timestamp = OffsetDateTime.now(clock).format(FILE_TS_FORMATTER);
        exportAuditor.recordSync(EXPORT_TYPE, writer.format(), EXPORT_LANGUAGE, null, Map.of("type", type.name()));
        log.info("parameter_export actor={} type={} format={} rows={} outcome=ok",
                actor(), type, writer.format(), rows.size());
        return ExportDownloadDto.builder()
                .fileName(FILE_PREFIX + type.fileSlug() + "_" + timestamp + "." + writer.extension())
                .contentType(writer.contentType())
                .content(content)
                .build();
    }

    // The PDF words the values ("Vidas iniciales: 3") instead of their JSON.
    private AuditCellTexts readableValues() {
        return new AuditCellTexts(ReportTexts.of(EXPORT_LANGUAGE), ZoneOffset.UTC, Map.of());
    }

    // The cover of the PDF and its readable table: active parameters in green.
    private ExportReportMeta printedReport(final ParameterExportType type, final int rowCount) {
        final ReportTexts texts = ReportTexts.of(EXPORT_LANGUAGE);
        final PdfTableLayout layout = PdfTableLayout.readableLayout()
                .withColumnWeights(PRINTED_WEIGHTS)
                .withNumericColumns(ParameterExportRows.NUMERIC_COLUMNS)
                .withTones(Map.of(ParameterExportRows.ACTIVE, PdfTableLayout.CellTone.POSITIVE,
                        ParameterExportRows.INACTIVE, PdfTableLayout.CellTone.MUTED));
        return reportMetaFactory.buildOnRequest(REPORT_PREFIX + type.name(),
                List.of(new ExportReportMeta.Item(texts.get("label.parameters"), String.valueOf(rowCount))),
                layout);
    }

    private static String actor() {
        final Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication == null ? "anonymous" : authentication.getName();
    }
}
