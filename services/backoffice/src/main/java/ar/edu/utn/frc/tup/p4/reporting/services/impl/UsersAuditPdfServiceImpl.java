package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportDownloadDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportReportMeta;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportTable;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.PdfTableLayout;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.UsersAuditPdfRequestDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.UsersAuditPdfRowDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.ExportFormat;
import ar.edu.utn.frc.tup.p4.reporting.services.ExportFileWriter;
import ar.edu.utn.frc.tup.p4.reporting.services.ExportFileWriters;
import ar.edu.utn.frc.tup.p4.reporting.services.UsersAuditPdfService;
import ar.edu.utn.frc.tup.p4.reporting.services.audit.ExportAuditor;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Prints the users and access history with the readable PDF layout. The
 * rows come worded from the screen; any identifier left in a cell is
 * redacted, and the export leaves its audit entry like the other files.
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class UsersAuditPdfServiceImpl implements UsersAuditPdfService {

    /** Key of the title and description of the report. */
    private static final String REPORT_KEY = "USERS_AUDIT";

    /** Same timestamp shape as the other exports. */
    private static final DateTimeFormatter FILE_TS_FORMATTER =
            DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss");

    /** Start of the file name. */
    private static final String FILE_PREFIX = "auditoria_usuarios_accesos_";

    /** Keys of the column headers, in column order. */
    private static final List<String> HEADER_KEYS = List.of("changed_at", "actor",
            "action", "kind", "subject", "changes");

    /** Widths of the columns: the changes need the most room. */
    private static final List<Float> WEIGHTS = List.of(1.2f, 1.7f, 2f, 1.3f, 1.7f, 3.2f);

    /** Writer of each export format. */
    private final ExportFileWriters fileWriters;

    /** Builds the cover of the PDF. */
    private final ExportReportMetaFactory reportMetaFactory;

    /** Records the export in the organization audit. */
    private final ExportAuditor exportAuditor;

    /** Clock of the timestamp of the file name. */
    private final Clock clock;

    /**
     * {@inheritDoc}
     */
    @Override
    public ExportDownloadDto export(final UsersAuditPdfRequestDto request) {
        final String language = ReportTexts.normalize(request.getLanguage());
        final ReportTexts texts = ReportTexts.of(language);
        final List<List<String>> rows = request.getRows().stream()
                .filter(Objects::nonNull)
                .map(UsersAuditPdfServiceImpl::cells)
                .toList();
        final ExportFileWriter writer = fileWriters.writerFor(ExportFormat.PDF);
        final ExportTable table = ExportTable.of(headers(texts), rows)
                .withMeta(cover(request, texts, rows.size(), language));
        final byte[] content = writer.write(table);
        exportAuditor.recordSync(REPORT_KEY, ExportFormat.PDF, language, null,
                auditDetails(request, rows.size(), content));
        log.info("users_audit_pdf rows={} outcome=ok", rows.size());
        return ExportDownloadDto.builder()
                .fileName(FILE_PREFIX + OffsetDateTime.now(clock).format(FILE_TS_FORMATTER)
                        + "." + writer.extension())
                .contentType(writer.contentType())
                .content(content)
                .build();
    }

    // The column headers, in the language of the report.
    static List<String> headers(final ReportTexts texts) {
        return HEADER_KEYS.stream().map(key -> texts.get("users_audit.header." + key)).toList();
    }

    // The cover: generation date, period, filters when there are any, and rows.
    private ExportReportMeta cover(final UsersAuditPdfRequestDto request,
                                   final ReportTexts texts, final int count,
                                   final String language) {
        final List<ExportReportMeta.Item> facts = new ArrayList<>();
        if (hasText(request.getPeriod())) {
            facts.add(new ExportReportMeta.Item(texts.get("label.period"),
                    ExportCells.redactIdentifiers(request.getPeriod().trim())));
        }
        facts.add(new ExportReportMeta.Item(texts.get("label.records"), String.valueOf(count)));
        // The rows come from the screen, not from a Backoffice read.
        facts.add(new ExportReportMeta.Item(texts.get("users_audit.source.label"),
                texts.get("users_audit.source.value")));
        final PdfTableLayout layout = PdfTableLayout.readableLayout()
                .withColumnWeights(WEIGHTS)
                .withoutEmptyColumns()
                .withRepeatCountColumn(2);
        final ExportReportMeta meta = reportMetaFactory.buildOnRequest(REPORT_KEY, facts, layout, language);
        return hasText(request.getFilters())
                ? meta.withSubtitle(texts.format("audit.filters",
                        ExportCells.redactIdentifiers(request.getFilters().trim())))
                : meta;
    }

    // What the audit of the export keeps: how many rows, the period and the
    // filters of the cover, and a SHA-256 of the PDF itself, so the file a
    // person holds can be matched against the record without storing it.
    private static Map<String, Object> auditDetails(final UsersAuditPdfRequestDto request,
                                                    final int rows, final byte[] file) {
        final Map<String, Object> details = new LinkedHashMap<>();
        details.put("rows", rows);
        details.put("period", text(request.getPeriod()));
        details.put("filters", text(request.getFilters()));
        details.put("sha256", fingerprint(file));
        return details;
    }

    // Hex SHA-256 of the bytes of the file, as it is downloaded.
    static String fingerprint(final byte[] file) {
        try {
            final byte[] hash = MessageDigest.getInstance("SHA-256").digest(file);
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is part of every Java runtime", e);
        }
    }

    // The cells of a row, in header order, never carrying an identifier.
    private static List<String> cells(final UsersAuditPdfRowDto row) {
        return List.of(text(row.getChangedAt()), text(row.getActor()), text(row.getAction()),
                text(row.getKind()), text(row.getSubject()), text(row.getChanges()));
    }

    private static String text(final String value) {
        return ExportCells.redactIdentifiers(value == null ? "" : value.trim());
    }

    private static boolean hasText(final String value) {
        return value != null && !value.isBlank();
    }
}
