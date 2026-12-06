package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import org.apache.poi.ss.usermodel.BorderStyle;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.HorizontalAlignment;
import org.apache.poi.ss.usermodel.VerticalAlignment;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import org.apache.poi.xssf.usermodel.XSSFCellStyle;
import org.apache.poi.xssf.usermodel.XSSFColor;
import org.apache.poi.xssf.usermodel.XSSFFont;

/**
 * Cell styles of a report spreadsheet: the cover (brand line, title, cards)
 * and the table. The colours are the ones of the PDF report.
 */
final class ExcelReportStyles {

    /** Dark navy of the title. */
    private static final int TITLE_COLOR = 0x1B253D;

    /** Blue-grey of the description and of the brand line. */
    private static final int MUTED_COLOR = 0x4A6FA5;

    /** Grey of the label of a card. */
    private static final int LABEL_COLOR = 0x6B7788;

    /** Pale blue behind the cards, the table header and the note. */
    private static final int PANEL_COLOR = 0xEEF3FA;

    /** Hairline of cards and table. */
    private static final int RULE_COLOR = 0xC9D5E6;

    /** Dark rule under the brand line. */
    private static final int BRAND_RULE_COLOR = 0x3B4A66;

    /** Font size of the title, in points. */
    private static final short TITLE_POINTS = 20;

    /** Font size of the description and of the brand line, in points. */
    private static final short LEAD_POINTS = 12;

    /** Font size of the value of a card, in points. */
    private static final short VALUE_POINTS = 14;

    /** Font size of labels, table and note, in points. */
    private static final short BODY_POINTS = 10;

    /** Bits to the right of the red byte of a colour. */
    private static final int RED_SHIFT = 16;

    /** Bits to the right of the green byte of a colour. */
    private static final int GREEN_SHIFT = 8;

    /** Sides of a boxed cell that get a hairline: top, bottom, left, right. */
    private static final int BORDER_SIDES = 4;

    /** The workbook the styles belong to. */
    private final SXSSFWorkbook workbook;

    /**
     * Creates the styles in a workbook.
     *
     * @param target workbook that will hold the report
     */
    ExcelReportStyles(final SXSSFWorkbook target) {
        this.workbook = target;
    }

    /**
     * The style of the brand line: right aligned, muted.
     *
     * @return the style
     */
    XSSFCellStyle brand() {
        final XSSFCellStyle style = base(font(LEAD_POINTS, false, MUTED_COLOR));
        style.setAlignment(HorizontalAlignment.RIGHT);
        style.setVerticalAlignment(VerticalAlignment.CENTER);
        return withBottomRule(style);
    }

    /**
     * The rule under the logo, which has no text.
     *
     * @return the style
     */
    XSSFCellStyle brandRule() {
        return withBottomRule(base(font(LEAD_POINTS, false, MUTED_COLOR)));
    }

    /**
     * The style of the title of the report.
     *
     * @return the style
     */
    XSSFCellStyle title() {
        final XSSFCellStyle style = base(font(TITLE_POINTS, true, TITLE_COLOR));
        style.setVerticalAlignment(VerticalAlignment.CENTER);
        return style;
    }

    /**
     * The style of the description under the title.
     *
     * @return the style
     */
    XSSFCellStyle description() {
        final XSSFCellStyle style = base(font(LEAD_POINTS, false, MUTED_COLOR));
        style.setVerticalAlignment(VerticalAlignment.TOP);
        return style;
    }

    /**
     * The label of a card (small, grey).
     *
     * @return the style
     */
    XSSFCellStyle cardLabel() {
        final XSSFCellStyle style = card(font(BODY_POINTS, false, LABEL_COLOR));
        style.setVerticalAlignment(VerticalAlignment.BOTTOM);
        return style;
    }

    /**
     * The value of a card (large, bold).
     *
     * @return the style
     */
    XSSFCellStyle cardValue() {
        final XSSFCellStyle style = card(font(VALUE_POINTS, true, TITLE_COLOR));
        style.setVerticalAlignment(VerticalAlignment.TOP);
        style.setAlignment(HorizontalAlignment.LEFT);
        return style;
    }

    /**
     * The header cell of the table.
     *
     * @return the style
     */
    XSSFCellStyle tableHeader() {
        final XSSFCellStyle style = boxed(font(BODY_POINTS, true, TITLE_COLOR));
        style.setFillForegroundColor(color(PANEL_COLOR));
        style.setFillPattern(FillPatternType.SOLID_FOREGROUND);
        style.setWrapText(true);
        style.setVerticalAlignment(VerticalAlignment.CENTER);
        return style;
    }

    /**
     * A data cell of the table.
     *
     * @return the style
     */
    XSSFCellStyle tableCell() {
        final XSSFCellStyle style = boxed(font(BODY_POINTS, false, TITLE_COLOR));
        style.setVerticalAlignment(VerticalAlignment.CENTER);
        return style;
    }

    /**
     * The panel of the note under the table.
     *
     * @return the style
     */
    XSSFCellStyle note() {
        final XSSFCellStyle style = card(font(BODY_POINTS, false, TITLE_COLOR));
        style.setWrapText(true);
        style.setVerticalAlignment(VerticalAlignment.CENTER);
        return style;
    }

    /**
     * The bold font of the label inside the note.
     *
     * @return the font
     */
    XSSFFont noteLabelFont() {
        return font(BODY_POINTS, true, TITLE_COLOR);
    }

    // A pale panel with hairlines, the look of a card.
    private XSSFCellStyle card(final XSSFFont font) {
        final XSSFCellStyle style = boxed(font);
        style.setFillForegroundColor(color(PANEL_COLOR));
        style.setFillPattern(FillPatternType.SOLID_FOREGROUND);
        return style;
    }

    private XSSFCellStyle boxed(final XSSFFont font) {
        final XSSFCellStyle style = base(font);
        for (int side = 0; side < BORDER_SIDES; side++) {
            setBorder(style, side);
        }
        return style;
    }

    private void setBorder(final XSSFCellStyle style, final int side) {
        final XSSFColor rule = color(RULE_COLOR);
        switch (side) {
            case 0 -> {
                style.setBorderTop(BorderStyle.THIN);
                style.setTopBorderColor(rule);
            }
            case 1 -> {
                style.setBorderBottom(BorderStyle.THIN);
                style.setBottomBorderColor(rule);
            }
            case 2 -> {
                style.setBorderLeft(BorderStyle.THIN);
                style.setLeftBorderColor(rule);
            }
            default -> {
                style.setBorderRight(BorderStyle.THIN);
                style.setRightBorderColor(rule);
            }
        }
    }

    private XSSFCellStyle withBottomRule(final XSSFCellStyle style) {
        style.setBorderBottom(BorderStyle.THIN);
        style.setBottomBorderColor(color(BRAND_RULE_COLOR));
        return style;
    }

    private XSSFCellStyle base(final XSSFFont font) {
        final XSSFCellStyle style = (XSSFCellStyle) workbook.createCellStyle();
        style.setFont(font);
        return style;
    }

    private XSSFFont font(final short points, final boolean bold,
                          final int rgb) {
        final XSSFFont font = (XSSFFont) workbook.createFont();
        font.setFontHeightInPoints(points);
        font.setBold(bold);
        font.setColor(color(rgb));
        return font;
    }

    private static XSSFColor color(final int rgb) {
        return new XSSFColor(new byte[] {(byte) (rgb >> RED_SHIFT),
            (byte) (rgb >> GREEN_SHIFT), (byte) rgb}, null);
    }
}
