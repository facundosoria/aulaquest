package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.reporting.dtos.export.PdfTableLayout;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.PdfTableLayout.CellTone;
import com.lowagie.text.Element;
import com.lowagie.text.Font;
import com.lowagie.text.FontFactory;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.Rectangle;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;

import java.awt.Color;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Draws the table of a report with the readable layout: banded rows, numbers
 * aligned to the right, proportional columns, colored states, and without
 * the columns the layout hides. A run of identical rows can be drawn once,
 * with the number of rows it stands for.
 */
final class PdfReadableTable {

    /** Up to this many columns the table uses the larger font. */
    private static final int ROOMY_COLUMNS = 7;

    /** Up to this many columns the table uses the regular font. */
    private static final int REGULAR_COLUMNS = 11;

    /** Font size of a table with few columns. */
    private static final float ROOMY_FONT_SIZE = 9f;

    /** Font size of a table with a regular number of columns. */
    private static final float REGULAR_FONT_SIZE = 8f;

    /** Font size of a wide table. */
    private static final float DENSE_FONT_SIZE = 7f;

    /** Padding of a cell of a table with few columns, in points. */
    private static final float ROOMY_PADDING = 6f;

    /** Padding of a cell of a table with a regular number of columns, in points. */
    private static final float REGULAR_PADDING = 4f;

    /** Padding of a cell of a wide table, in points. */
    private static final float DENSE_PADDING = 3f;


    /** Width of a text column when the layout gives none. */
    private static final float TEXT_WEIGHT = 2f;

    /** Width of a numeric column when the layout gives none. */
    private static final float NUMBER_WEIGHT = 1f;

    /** Space above the table, in points. */
    private static final float TABLE_SPACING = 12f;

    /** Width of the rule under the header row, in points. */
    private static final float HEADER_RULE_WIDTH = 1.2f;

    /** Width of the line between rows, in points. */
    private static final float ROW_RULE_WIDTH = 0.5f;

    /** Background of every other data row. */
    private static final Color BAND_COLOR = new Color(248, 250, 252);

    /** Green of a good state. */
    private static final Color POSITIVE_COLOR = new Color(4, 120, 87);

    /** Amber of a state to watch. */
    private static final Color WARNING_COLOR = new Color(180, 83, 9);

    /** Red of a state that needs action. */
    private static final Color DANGER_COLOR = new Color(185, 28, 28);

    /** Text of the regular cells. */
    private static final Color BODY_COLOR = new Color(30, 41, 59);

    private PdfReadableTable() {
        // Static pieces only: nothing to build.
    }

    // Builds the table, or a sentence when no row is left to draw.
    static Element build(final List<String> headers, final List<List<String>> rows,
                         final PdfTableLayout layout, final ReportTexts texts) {
        final int columnCount = columnCount(headers, rows);
        final List<List<String>> drawn = joinRepeats(rows, columnCount, layout.repeatCountColumn());
        final List<Integer> visible = visibleColumns(columnCount, drawn, layout);
        if (visible.isEmpty() || drawn.isEmpty()) {
            return new Paragraph(texts.get("table.empty"), FontFactory.getFont(
                    FontFactory.HELVETICA, ROOMY_FONT_SIZE, PdfStyle.MUTED_TEXT_COLOR));
        }
        final float fontSize = fontSizeFor(visible.size());
        final float padding = paddingFor(visible.size());
        final PdfPTable table = new PdfPTable(visible.size());
        table.setWidthPercentage(PdfStyle.FULL_WIDTH);
        table.setSpacingBefore(TABLE_SPACING);
        table.setWidths(widthsOf(visible, layout, columnCount));
        table.setHeaderRows(1);
        final Font headerFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, fontSize,
                PdfStyle.HEADER_TEXT_COLOR);
        for (int column : visible) {
            final String header = column < headers.size() ? headers.get(column) : "";
            table.addCell(headerCell(header, headerFont, padding, layout.numericColumns().contains(column)));
        }
        final Fonts fonts = new Fonts(fontSize);
        for (int index = 0; index < drawn.size(); index++) {
            final List<String> row = drawn.get(index);
            final boolean banded = index % 2 == 1;
            for (int column : visible) {
                final String text = column < row.size() && row.get(column) != null ? row.get(column) : "";
                table.addCell(dataCell(text, fonts.of(layout.tones().get(text)), padding, banded,
                        layout.numericColumns().contains(column)));
            }
        }
        return table;
    }

    private static int columnCount(final List<String> headers, final List<List<String>> rows) {
        if (!headers.isEmpty()) {
            return headers.size();
        }
        return rows.stream().filter(row -> row != null).findFirst().map(List::size).orElse(0);
    }

    // A run of identical rows becomes its first row, with "(×n)" in the column
    // that tells repetitions; the order of the rows does not change.
    static List<List<String>> joinRepeats(final List<List<String>> rows, final int columnCount,
                                          final int countColumn) {
        final List<List<String>> present = rows.stream().filter(row -> row != null).toList();
        if (countColumn < 0 || countColumn >= columnCount) {
            return present;
        }
        final List<List<String>> joined = new ArrayList<>(present.size());
        int index = 0;
        while (index < present.size()) {
            final List<String> row = present.get(index);
            int run = 1;
            while (index + run < present.size() && present.get(index + run).equals(row)) {
                run++;
            }
            joined.add(run == 1 ? row : withCount(row, countColumn, run));
            index += run;
        }
        return joined;
    }

    private static List<String> withCount(final List<String> row, final int column, final int run) {
        final List<String> copy = new ArrayList<>(row);
        if (column < copy.size()) {
            copy.set(column, copy.get(column) + " (×" + run + ")");
        }
        return copy;
    }

    static List<Integer> visibleColumns(final int columnCount, final List<List<String>> rows,
                                        final PdfTableLayout layout) {
        final List<Integer> visible = new ArrayList<>(columnCount);
        for (int column = 0; column < columnCount; column++) {
            if (layout.hiddenColumns().contains(column)) {
                continue;
            }
            if (layout.hideEmptyColumns() && isEmpty(rows, column)) {
                continue;
            }
            visible.add(column);
        }
        return visible;
    }

    private static boolean isEmpty(final List<List<String>> rows, final int column) {
        return rows.stream().allMatch(row -> column >= row.size()
                || row.get(column) == null || row.get(column).isBlank());
    }

    private static float fontSizeFor(final int columns) {
        if (columns <= ROOMY_COLUMNS) {
            return ROOMY_FONT_SIZE;
        }
        return columns <= REGULAR_COLUMNS ? REGULAR_FONT_SIZE : DENSE_FONT_SIZE;
    }

    private static float paddingFor(final int columns) {
        if (columns <= ROOMY_COLUMNS) {
            return ROOMY_PADDING;
        }
        return columns <= REGULAR_COLUMNS ? REGULAR_PADDING : DENSE_PADDING;
    }

    private static float[] widthsOf(final List<Integer> visible, final PdfTableLayout layout,
                                    final int columnCount) {
        final boolean weighted = layout.columnWeights().size() == columnCount;
        final float[] widths = new float[visible.size()];
        for (int i = 0; i < visible.size(); i++) {
            final int column = visible.get(i);
            if (weighted) {
                widths[i] = layout.columnWeights().get(column);
            } else {
                widths[i] = layout.numericColumns().contains(column) ? NUMBER_WEIGHT : TEXT_WEIGHT;
            }
        }
        return widths;
    }

    private static PdfPCell headerCell(final String text, final Font font, final float padding,
                                       final boolean numeric) {
        final PdfPCell cell = new PdfPCell(new Phrase(text, font));
        cell.setBackgroundColor(PdfStyle.HEADER_BACKGROUND);
        cell.setBorder(Rectangle.BOTTOM);
        cell.setBorderWidthBottom(HEADER_RULE_WIDTH);
        cell.setBorderColor(PdfStyle.RULE_COLOR);
        cell.setPadding(padding);
        cell.setVerticalAlignment(Element.ALIGN_BOTTOM);
        alignNumber(cell, numeric, padding);
        return cell;
    }

    private static PdfPCell dataCell(final String text, final Font font, final float padding,
                                     final boolean banded, final boolean numeric) {
        final PdfPCell cell = new PdfPCell(new Phrase(text, font));
        cell.setBorder(Rectangle.BOTTOM);
        cell.setBorderWidthBottom(ROW_RULE_WIDTH);
        cell.setBorderColor(PdfStyle.BORDER_COLOR);
        cell.setPadding(padding);
        cell.setVerticalAlignment(Element.ALIGN_TOP);
        alignNumber(cell, numeric, padding);
        if (banded) {
            cell.setBackgroundColor(BAND_COLOR);
        }
        return cell;
    }

    private static void alignNumber(final PdfPCell cell, final boolean numeric, final float padding) {
        cell.setHorizontalAlignment(numeric ? Element.ALIGN_RIGHT : Element.ALIGN_LEFT);
        if (numeric) {
            // Twice the padding at its right, so a number does not touch the next column.
            cell.setPaddingRight(padding + padding);
        }
    }

    /** The fonts of the data cells: the regular one and one per tone. */
    private static final class Fonts {

        /** Font of a cell without a tone. */
        private final Font regular;

        /** Font of each tone. */
        private final Map<CellTone, Font> toned = new EnumMap<>(CellTone.class);

        private Fonts(final float size) {
            this.regular = FontFactory.getFont(FontFactory.HELVETICA, size, BODY_COLOR);
            toned.put(CellTone.POSITIVE, FontFactory.getFont(FontFactory.HELVETICA_BOLD, size, POSITIVE_COLOR));
            toned.put(CellTone.WARNING, FontFactory.getFont(FontFactory.HELVETICA_BOLD, size, WARNING_COLOR));
            toned.put(CellTone.DANGER, FontFactory.getFont(FontFactory.HELVETICA_BOLD, size, DANGER_COLOR));
            toned.put(CellTone.MUTED, FontFactory.getFont(FontFactory.HELVETICA, size,
                    PdfStyle.MUTED_TEXT_COLOR));
        }

        private Font of(final CellTone tone) {
            return tone == null ? regular : toned.get(tone);
        }
    }
}
