package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportReportMeta;
import ar.edu.utn.frc.tup.p4.reporting.services.PdfStreamGenerator;
import com.lowagie.text.Document;
import com.lowagie.text.DocumentException;
import com.lowagie.text.Font;
import com.lowagie.text.FontFactory;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfWriter;
import lombok.NoArgsConstructor;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Objects;

/**
 * {@link PdfStreamGenerator} using OpenPDF with the built-in Helvetica font.
 * Known limit: Helvetica is not embedded and uses WinAnsi (Latin-1), so
 * characters outside it (emoji, CJK, some symbols) are dropped from cells.
 * A report that carries its information gets a cover and a footer: see
 * {@link PdfReportCover} and {@link PdfReportFooter}; one whose layout is
 * readable draws its table with {@link PdfReadableTable}.
 */
@Service
@NoArgsConstructor
public class PdfStreamGeneratorImpl implements PdfStreamGenerator {

    /** Font size for report table headers. */
    private static final float HEADER_FONT_SIZE = 9f;

    /** Font size for report table data cells. */
    private static final float DATA_FONT_SIZE = 8f;

    /** Padding of a header cell, in points. */
    private static final float HEADER_PADDING = 6f;

    /** Padding of a data cell, in points. */
    private static final float DATA_PADDING = 5f;

    /** Margin of every page side, in points. */
    private static final float PAGE_MARGIN = 20f;

    /** Bottom margin of a report with a footer: room for its line. */
    private static final float FOOTER_MARGIN = 44f;

    /** Space above the table, in points. */
    private static final float TABLE_SPACING = 10f;

    /** Shown in a report that has no row. */
    private static final String NO_RECORDS = "No hay registros para mostrar.";

    /**
     * {@inheritDoc}
     */
    @Override
    public void writePdf(final List<String> headers,
                         final List<List<String>> rows,
                         final OutputStream outputStream) throws IOException {
        writePdf(null, headers, rows, outputStream);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void writePdf(final ExportReportMeta meta,
                         final List<String> headers,
                         final List<List<String>> rows,
                         final OutputStream outputStream) throws IOException {
        if (outputStream == null) {
            throw new IllegalArgumentException("OutputStream must not be null");
        }
        final float bottomMargin = meta == null ? PAGE_MARGIN : FOOTER_MARGIN;
        try (Document document = new Document(PageSize.A4.rotate(),
                PAGE_MARGIN, PAGE_MARGIN, PAGE_MARGIN, bottomMargin)) {
            registerWriter(document, outputStream, meta);
            document.open();
            if (meta != null) {
                PdfReportCover.add(document, meta);
            }
            if (meta != null && meta.tableLayout().readable()) {
                document.add(PdfReadableTable.build(textsOf(headers), rowsOf(rows),
                        meta.tableLayout(), ReportTexts.of(meta.language())));
                return;
            }
            final int columnCount = resolveColumnCount(headers, rows);
            if (columnCount == 0 || rows == null
                    || rows.stream().noneMatch(Objects::nonNull)) {
                // A header-only table would make OpenPDF close a
                // document with no pages.
                document.add(new Paragraph(NO_RECORDS));
            } else {
                document.add(buildTable(headers, rows, columnCount, meta));
            }
        } catch (DocumentException e) {
            throw new IOException("Failed to generate PDF document", e);
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public byte[] generatePdfBytes(final List<String> headers,
                                   final List<List<String>> rows) {
        return generatePdfBytes(null, headers, rows);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public byte[] generatePdfBytes(final ExportReportMeta meta,
                                   final List<String> headers,
                                   final List<List<String>> rows) {
        final ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try {
            writePdf(meta, headers, rows, baos);
        } catch (IOException e) {
            throw new UncheckedIOException(
                    "Error generating PDF bytes in memory", e);
        }
        return baos.toByteArray();
    }

    // The writer is closed by the document; a report with information
    // also asks it for the footer of every page.
    private static void registerWriter(final Document document,
                                       final OutputStream outputStream,
                                       final ExportReportMeta meta) {
        if (meta == null) {
            PdfWriter.getInstance(document, outputStream);
        } else {
            PdfWriter.getInstance(document, outputStream)
                    .setPageEvent(new PdfReportFooter(meta));
        }
    }

    private static PdfPTable buildTable(final List<String> headers,
                                        final List<List<String>> rows,
                                        final int columnCount,
                                        final ExportReportMeta meta) {
        final PdfPTable table = new PdfPTable(columnCount);
        table.setWidthPercentage(PdfStyle.FULL_WIDTH);
        table.setSpacingBefore(TABLE_SPACING);
        PdfTableCellStyler.applyColumnWidths(table, meta, columnCount);
        addHeaderRow(table, headers);
        addDataRows(table, rows, columnCount, meta);
        return table;
    }

    private static void addHeaderRow(final PdfPTable table,
                                     final List<String> headers) {
        if (headers == null || headers.isEmpty()) {
            return;
        }
        final Font headerFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD,
                HEADER_FONT_SIZE, PdfStyle.HEADER_TEXT_COLOR);
        for (String header : headers) {
            table.addCell(headerCell(header, headerFont));
        }
        table.setHeaderRows(1);
    }

    private static void addDataRows(final PdfPTable table,
                                    final List<List<String>> rows,
                                    final int columnCount,
                                    final ExportReportMeta meta) {
        if (rows == null) {
            return;
        }
        final PdfTableCellStyler styler =
                PdfTableCellStyler.from(meta, DATA_FONT_SIZE);
        for (List<String> row : rows) {
            if (row != null) {
                addDataRow(table, row, columnCount, styler);
            }
        }
    }

    private static void addDataRow(final PdfPTable table,
                                   final List<String> row,
                                   final int columnCount,
                                   final PdfTableCellStyler styler) {
        for (int i = 0; i < columnCount; i++) {
            final String raw = i < row.size() ? row.get(i) : "";
            table.addCell(dataCell(raw, styler));
        }
    }

    private static PdfPCell headerCell(final String text, final Font font) {
        final PdfPCell cell = new PdfPCell(new Phrase(textOf(text), font));
        cell.setBackgroundColor(PdfStyle.HEADER_BACKGROUND);
        cell.setBorderColor(PdfStyle.BORDER_COLOR);
        cell.setPadding(HEADER_PADDING);
        return cell;
    }

    private static PdfPCell dataCell(final String text,
                                     final PdfTableCellStyler styler) {
        final String display = styler.formatText(textOf(text));
        final PdfPCell cell = new PdfPCell(
                new Phrase(display, styler.fontFor(display)));
        cell.setBorderColor(PdfStyle.BORDER_COLOR);
        cell.setPadding(DATA_PADDING);
        return cell;
    }

    private static List<String> textsOf(final List<String> headers) {
        return headers == null ? List.of() : headers;
    }

    private static List<List<String>> rowsOf(final List<List<String>> rows) {
        return rows == null ? List.of() : rows;
    }

    private static String textOf(final String value) {
        return value != null ? value : "";
    }

    private static int resolveColumnCount(final List<String> headers,
                                          final List<List<String>> rows) {
        if (headers != null && !headers.isEmpty()) {
            return headers.size();
        }
        if (rows != null && !rows.isEmpty() && rows.get(0) != null) {
            return rows.get(0).size();
        }
        return 0;
    }
}
