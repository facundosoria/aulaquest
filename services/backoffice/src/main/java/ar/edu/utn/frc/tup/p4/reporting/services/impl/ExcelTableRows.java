package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.xssf.streaming.SXSSFCell;
import org.apache.poi.xssf.streaming.SXSSFRow;
import org.apache.poi.xssf.streaming.SXSSFSheet;

import java.math.BigDecimal;
import java.util.List;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * The header row and the data rows of a spreadsheet table. A cell is a
 * string cell, which Excel never evaluates as a formula, so a text like
 * {@code =1+1} needs no sanitizing here (CSV does). Only a plain number in
 * a numeric column becomes a numeric cell, and an empty one a blank cell.
 */
final class ExcelTableRows {

    /** Longest text an Excel cell accepts. */
    private static final int MAX_CELL_LENGTH = 32767;

    /** Tail of a text that was cut to fit a cell. */
    private static final String TRUNCATION_MARKER = "...";

    /** Plain decimal: optional minus, no leading zeros, dot separator. */
    private static final Pattern PLAIN_NUMBER =
            Pattern.compile("-?(0|[1-9]\\d*)(\\.\\d+)?");

    /** Digits a double keeps exactly; a longer number stays text. */
    private static final int MAX_EXACT_DIGITS = 15;

    private ExcelTableRows() {
    }

    // Number of columns: the headers, or else the first row.
    static int columnCount(final List<String> headers,
                           final List<List<String>> rows) {
        if (headers != null && !headers.isEmpty()) {
            return headers.size();
        }
        if (rows != null && !rows.isEmpty() && rows.get(0) != null) {
            return rows.get(0).size();
        }
        return 0;
    }

    // Writes the header row; returns the row where the data starts.
    static int header(final SXSSFSheet sheet, final int rowIndex,
                      final List<String> headers, final CellStyle style) {
        if (headers == null || headers.isEmpty()) {
            return rowIndex;
        }
        final SXSSFRow headerRow = sheet.createRow(rowIndex);
        for (int i = 0; i < headers.size(); i++) {
            final SXSSFCell cell = headerRow.createCell(i);
            cell.setCellValue(textOf(headers.get(i)));
            cell.setCellStyle(style);
        }
        return rowIndex + 1;
    }

    // Writes the data rows, each cell with the style, if there is one.
    static void data(final SXSSFSheet sheet, final List<List<String>> rows,
                     final int firstRow, final int width,
                     final Set<Integer> numericColumns, final CellStyle style) {
        if (rows == null) {
            return;
        }
        int rowIdx = firstRow;
        for (List<String> row : rows) {
            if (row != null) {
                dataRow(sheet.createRow(rowIdx++), row, width, numericColumns,
                        style);
            }
        }
    }

    private static void dataRow(final SXSSFRow dataRow, final List<String> row,
                                final int width,
                                final Set<Integer> numericColumns,
                                final CellStyle style) {
        for (int i = 0; i < width; i++) {
            final String value = i < row.size() ? row.get(i) : null;
            final boolean numeric = numericColumns.contains(i);
            if (numeric && (value == null || value.isEmpty())) {
                // A hidden value is a blank cell, not "" text: charts and
                // ISBLANK see it as empty, never as 0.
                styled(dataRow.createCell(i, CellType.BLANK), style);
            } else {
                writeCell(styled(dataRow.createCell(i), style), value,
                        numeric);
            }
        }
    }

    private static SXSSFCell styled(final SXSSFCell cell,
                                    final CellStyle style) {
        if (style != null) {
            cell.setCellStyle(style);
        }
        return cell;
    }

    private static void writeCell(final SXSSFCell cell, final String value,
                                  final boolean numeric) {
        final OptionalDouble number = numeric
                ? numberOf(value) : OptionalDouble.empty();
        if (number.isPresent()) {
            cell.setCellValue(number.getAsDouble());
        } else {
            cell.setCellValue(textOf(value));
        }
    }

    // Only a plain number becomes a numeric cell: "=1+1", "-2+3", "007" or
    // an empty cell stay text, and so does a number a double would round.
    private static OptionalDouble numberOf(final String value) {
        if (value == null || !PLAIN_NUMBER.matcher(value).matches()) {
            return OptionalDouble.empty();
        }
        final BigDecimal number = new BigDecimal(value);
        if (number.precision() > MAX_EXACT_DIGITS) {
            return OptionalDouble.empty();
        }
        return OptionalDouble.of(number.doubleValue());
    }

    // Excel rejects cells over 32767 chars; a longer text is cut and marked.
    private static String textOf(final String value) {
        if (value == null) {
            return "";
        }
        if (value.length() <= MAX_CELL_LENGTH) {
            return value;
        }
        return value.substring(0, MAX_CELL_LENGTH - TRUNCATION_MARKER.length())
                + TRUNCATION_MARKER;
    }
}
