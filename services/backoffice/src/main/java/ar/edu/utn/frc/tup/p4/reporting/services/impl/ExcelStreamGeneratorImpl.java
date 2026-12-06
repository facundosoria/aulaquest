package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportTable;
import ar.edu.utn.frc.tup.p4.reporting.services.ExcelStreamGenerator;
import lombok.NoArgsConstructor;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.IndexedColors;
import org.apache.poi.xssf.streaming.SXSSFSheet;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Set;

/**
 * {@link ExcelStreamGenerator} backed by the Apache POI SXSSF streaming API.
 * The cells are written by {@link ExcelTableRows}; a table that carries the
 * information of its report is laid out by {@link ExcelReportSheet}.
 */
@Service
@NoArgsConstructor
public class ExcelStreamGeneratorImpl implements ExcelStreamGenerator {

    /** Default sheet name for the export. */
    private static final String DEFAULT_SHEET_NAME = "Report";

    /** Number of rows kept in memory window before flushing to disk. */
    private static final int ROW_ACCESS_WINDOW_SIZE = 100;

    /** Default column width in 1/256th of a character width (20 characters). */
    private static final int DEFAULT_COLUMN_WIDTH = 20 * 256;

    /** Font size of the header row, in points. */
    private static final short HEADER_FONT_POINTS = 10;

    /**
     * {@inheritDoc}
     */
    @Override
    public void writeExcel(final List<String> headers,
                           final List<List<String>> rows,
                           final OutputStream outputStream) throws IOException {
        writeExcel(headers, rows, Set.of(), outputStream);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void writeExcel(final List<String> headers,
                           final List<List<String>> rows,
                           final Set<Integer> numericColumns,
                           final OutputStream outputStream) throws IOException {
        if (outputStream == null) {
            throw new IllegalArgumentException("OutputStream must not be null");
        }
        try (SXSSFWorkbook workbook = new SXSSFWorkbook(ROW_ACCESS_WINDOW_SIZE)) {
            try {
                final SXSSFSheet sheet = workbook.createSheet(DEFAULT_SHEET_NAME);
                final int columnCount = ExcelTableRows.columnCount(headers, rows);
                for (int c = 0; c < columnCount; c++) {
                    sheet.setColumnWidth(c, DEFAULT_COLUMN_WIDTH);
                }
                final int firstDataRow = ExcelTableRows.header(sheet, 0, headers, createHeaderStyle(workbook));
                ExcelTableRows.data(sheet, rows, firstDataRow, columnCount,
                        numericColumns == null ? Set.of() : numericColumns, null);
                workbook.write(outputStream);
            } finally {
                // Deletes the temporary files SXSSF spills its rows to.
                workbook.dispose();
            }
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public byte[] generateExcelBytes(final List<String> headers, final List<List<String>> rows) {
        return generateExcelBytes(headers, rows, Set.of());
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public byte[] generateExcelBytes(final List<String> headers, final List<List<String>> rows,
                                     final Set<Integer> numericColumns) {
        final ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try {
            writeExcel(headers, rows, numericColumns, baos);
        } catch (IOException e) {
            throw new UncheckedIOException("Error generating Excel XLSX bytes in memory", e);
        }
        return baos.toByteArray();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public byte[] generateExcelBytes(final ExportTable table) {
        if (table.meta() == null) {
            return generateExcelBytes(table.headers(), table.rows(), table.numericColumns());
        }
        final ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (SXSSFWorkbook workbook = new SXSSFWorkbook(ROW_ACCESS_WINDOW_SIZE)) {
            try {
                ExcelReportSheet.write(workbook, table);
                workbook.write(baos);
            } finally {
                workbook.dispose();
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Error generating Excel XLSX bytes in memory", e);
        }
        return baos.toByteArray();
    }

    private static CellStyle createHeaderStyle(final SXSSFWorkbook workbook) {
        final CellStyle style = workbook.createCellStyle();
        final Font font = workbook.createFont();
        font.setBold(true);
        font.setFontHeightInPoints(HEADER_FONT_POINTS);
        style.setFont(font);
        style.setFillForegroundColor(IndexedColors.GREY_25_PERCENT.getIndex());
        style.setFillPattern(FillPatternType.SOLID_FOREGROUND);
        return style;
    }
}
