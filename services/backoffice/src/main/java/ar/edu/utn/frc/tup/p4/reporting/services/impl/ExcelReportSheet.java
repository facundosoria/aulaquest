package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportReportMeta;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportTable;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.ss.util.WorkbookUtil;
import org.apache.poi.xssf.streaming.SXSSFSheet;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;

import java.util.List;

/**
 * The sheet of a report: the cover, the table with its header, the note
 * under it, and the settings of the sheet (filter, page).
 */
final class ExcelReportSheet {

    /** Sheet name when the report does not give one. */
    private static final String DEFAULT_SHEET_NAME = "Report";

    /** Narrowest a column of the table is, in characters. */
    private static final int MIN_COLUMN_CHARS = 12;

    /** Narrowest the first column is: the logo has to fit over it. */
    private static final int FIRST_COLUMN_CHARS = 18;

    /** Widest a column of the table is, in characters. */
    private static final int MAX_COLUMN_CHARS = 48;

    /** Width of a character, in the 1/256ths POI measures columns in. */
    private static final int CHAR_WIDTH_UNITS = 256;

    /** Rows between the table and its note. */
    private static final int NOTE_GAP = 2;

    private ExcelReportSheet() {
    }

    /**
     * Writes the sheet of a report in a workbook.
     *
     * @param workbook workbook being written
     * @param table table that carries the information of its report
     */
    static void write(final SXSSFWorkbook workbook, final ExportTable table) {
        final ExportReportMeta meta = table.meta();
        final String name = meta.sheetName().isBlank()
                ? DEFAULT_SHEET_NAME : meta.sheetName();
        final SXSSFSheet sheet = workbook.createSheet(
                WorkbookUtil.createSafeSheetName(name));
        final int columns = ExcelTableRows.columnCount(table.headers(),
                table.rows());
        sizeColumns(sheet, table, columns);
        final ExcelReportStyles styles = new ExcelReportStyles(workbook);
        final ExcelReportCover cover = new ExcelReportCover(workbook, sheet,
                styles);
        final int headerRow = cover.write(meta, columns);
        final int firstRow = ExcelTableRows.header(sheet, headerRow,
                table.headers(), styles.tableHeader());
        ExcelTableRows.data(sheet, table.rows(), firstRow, columns,
                table.numericColumns(), styles.tableCell());
        final int lastRow = firstRow + table.rows().size() - 1;
        cover.writeNote(Math.max(lastRow, headerRow) + NOTE_GAP, meta.note(),
                columns);
        settle(sheet, headerRow, lastRow, columns, meta);
    }

    // Filters the table and sets the page to print. Nothing is frozen: the
    // cover above the table would stay fixed and leave no room to scroll.
    private static void settle(final SXSSFSheet sheet, final int headerRow,
                               final int lastRow, final int columns,
                               final ExportReportMeta meta) {
        final ReportTexts texts = ReportTexts.of(meta.language());
        if (lastRow >= headerRow && columns > 0) {
            sheet.setAutoFilter(new CellRangeAddress(headerRow, lastRow, 0,
                    columns - 1));
        }
        sheet.setDisplayGridlines(false);
        sheet.setFitToPage(true);
        sheet.getPrintSetup().setLandscape(true);
        sheet.getPrintSetup().setFitWidth((short) 1);
        sheet.getPrintSetup().setFitHeight((short) 0);
        sheet.getFooter().setLeft(meta.title());
        sheet.getFooter().setRight(texts.get("footer.page")
                + " &P " + texts.get("footer.of") + " &N");
    }

    // Each column fits its longest text, within a range.
    private static void sizeColumns(final SXSSFSheet sheet,
                                    final ExportTable table,
                                    final int columns) {
        for (int c = 0; c < columns; c++) {
            final int longest = Math.max(headerLength(table.headers(), c),
                    longestCell(table.rows(), c));
            final int narrowest = c == 0 ? FIRST_COLUMN_CHARS : MIN_COLUMN_CHARS;
            final int chars = Math.min(MAX_COLUMN_CHARS,
                    Math.max(narrowest, longest + 2));
            sheet.setColumnWidth(c, chars * CHAR_WIDTH_UNITS);
        }
    }

    // A header wraps over two lines, so half of it is what has to fit.
    private static int headerLength(final List<String> headers, final int c) {
        return c < headers.size() && headers.get(c) != null
                ? headers.get(c).length() / 2 : 0;
    }

    private static int longestCell(final List<List<String>> rows,
                                   final int column) {
        int longest = 0;
        for (List<String> row : rows) {
            if (row != null && column < row.size() && row.get(column) != null) {
                longest = Math.max(longest, row.get(column).length());
            }
        }
        return longest;
    }
}
