package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportReportMeta;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.ClientAnchor;
import org.apache.poi.ss.usermodel.Drawing;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.util.Units;
import org.apache.poi.xssf.streaming.SXSSFCell;
import org.apache.poi.xssf.streaming.SXSSFRow;
import org.apache.poi.xssf.streaming.SXSSFSheet;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import org.apache.poi.xssf.usermodel.XSSFClientAnchor;
import org.apache.poi.xssf.usermodel.XSSFRichTextString;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Base64;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The cover of a report spreadsheet, drawn above its table: the logo and the
 * name of the organization, the title and description of the report and a
 * card for each fact of the run. It also writes the note under the table.
 */
@Slf4j
@RequiredArgsConstructor
final class ExcelReportCover {

    /** Logo as a base64 data URL: only the formats Excel draws from bytes. */
    private static final Pattern LOGO_DATA_URL = Pattern.compile(
            "^data:image/(png|jpeg|jpg);base64,([A-Za-z0-9+/=]+)$");

    /** Height of each of the two rows of the brand line, in points. */
    private static final float BRAND_ROW_POINTS = 24f;

    /** Height of the spacer rows, in points. */
    private static final float SPACER_POINTS = 8f;

    /** Height of the title row, in points. */
    private static final float TITLE_POINTS = 32f;

    /** Height of the description row, in points. */
    private static final float DESCRIPTION_POINTS = 20f;

    /** Height of the label row of a card, in points. */
    private static final float CARD_LABEL_POINTS = 20f;

    /** Height of the value row of a card, in points. */
    private static final float CARD_VALUE_POINTS = 28f;

    /** Height of the note row, in points. */
    private static final float NOTE_POINTS = 30f;

    /** Height of the logo, in pixels. */
    private static final int LOGO_HEIGHT_PX = 56;

    /** Widest the logo may be, in pixels: it must fit the first column. */
    private static final int LOGO_MAX_WIDTH_PX = 110;

    /** Gap above the logo, in pixels. */
    private static final int LOGO_TOP_PX = 4;

    /** Pixels in a point, to place the logo over the second row. */
    private static final double PX_PER_POINT = 96d / 72d;

    /** Group of the pattern that holds the format of the logo. */
    private static final int FORMAT_GROUP = 1;

    /** Group of the pattern that holds the bytes of the logo. */
    private static final int BYTES_GROUP = 2;

    /** Mark that opens the note. */
    private static final String NOTE_MARK = "ℹ  ";

    /** Spacer row between the brand line (rows 0 and 1) and the title. */
    private static final int BRAND_GAP_ROW = 2;

    /** Row of the report title. */
    private static final int TITLE_ROW = 3;

    /** Row of the report description. */
    private static final int DESCRIPTION_ROW = 4;

    /** Spacer row between the description and what follows it. */
    private static final int DESCRIPTION_GAP_ROW = 5;

    /** First row after the fixed header: the cards, or else the table. */
    private static final int FIRST_FREE_ROW = 6;

    /** Workbook being written, which owns the pictures. */
    private final SXSSFWorkbook workbook;

    /** Sheet of the report. */
    private final SXSSFSheet sheet;

    /** Styles of the workbook. */
    private final ExcelReportStyles styles;

    /**
     * Writes the cover from the first row and says where the table starts.
     *
     * @param meta what the report says about itself
     * @param columns number of columns of the table
     * @return index of the row of the table header
     */
    int write(final ExportReportMeta meta, final int columns) {
        final int last = Math.max(columns, 1) - 1;
        brandLine(meta, last);
        placeLogo(meta.organization().logoDataUrl());
        row(BRAND_GAP_ROW, SPACER_POINTS);
        textRow(TITLE_ROW, TITLE_POINTS, meta.title(), last, styles.title());
        textRow(DESCRIPTION_ROW, DESCRIPTION_POINTS, meta.description(), last,
                styles.description());
        int next = DESCRIPTION_GAP_ROW;
        if (!meta.subtitle().isBlank()) {
            textRow(next++, DESCRIPTION_POINTS, meta.subtitle(), last,
                    styles.description());
        }
        row(next++, SPACER_POINTS);
        if (!meta.info().isEmpty()) {
            cards(next, meta.info(), last);
            next += 2;
        }
        if (!meta.secondaryInfo().isEmpty()) {
            cards(next, meta.secondaryInfo(), last);
            next += 2;
        }
        if (!meta.info().isEmpty() || !meta.secondaryInfo().isEmpty()) {
            row(next++, SPACER_POINTS);
        }
        return next;
    }

    /**
     * Writes the note under the table, if the report has one.
     *
     * @param rowIndex row where the note goes
     * @param note "Label: text" or empty
     * @param columns number of columns of the table
     */
    void writeNote(final int rowIndex, final String note, final int columns) {
        if (note == null || note.isBlank()) {
            return;
        }
        final int last = Math.max(columns, 1) - 1;
        final SXSSFRow noteRow = row(rowIndex, NOTE_POINTS);
        fill(noteRow, 0, last, styles.note());
        final XSSFRichTextString text = new XSSFRichTextString(
                NOTE_MARK + note);
        final int colon = note.indexOf(':');
        if (colon > 0) {
            text.applyFont(NOTE_MARK.length(),
                    NOTE_MARK.length() + colon + 1, styles.noteLabelFont());
        }
        noteRow.getCell(0).setCellValue(text);
        merge(rowIndex, rowIndex, 0, last);
    }

    // "<organization>   |   Reporte" over the table, with a rule below.
    private void brandLine(final ExportReportMeta meta, final int last) {
        final SXSSFRow top = row(0, BRAND_ROW_POINTS);
        final SXSSFRow bottom = row(1, BRAND_ROW_POINTS);
        final int from = last > 0 ? 1 : 0;
        fill(top, from, last, styles.brand());
        fill(bottom, 0, last, styles.brandRule());
        fill(bottom, from, last, styles.brand());
        top.getCell(from).setCellValue(brandText(meta));
        merge(0, 1, from, last);
    }

    private static String brandText(final ExportReportMeta meta) {
        final String name = meta.organization().name();
        final String word = ReportTexts.of(meta.language()).get("brand.word");
        return name == null || name.isBlank()
                ? word : name + "   |   " + word;
    }

    private void textRow(final int index, final float points,
                         final String text, final int last,
                         final CellStyle style) {
        final SXSSFRow textRow = row(index, points);
        fill(textRow, 0, last, style);
        textRow.getCell(0).setCellValue(text);
        merge(index, index, 0, last);
    }

    // One card per fact, side by side; the last one takes the leftover.
    private void cards(final int first, final List<ExportReportMeta.Item> info,
                       final int last) {
        final SXSSFRow labels = row(first, CARD_LABEL_POINTS);
        final SXSSFRow values = row(first + 1, CARD_VALUE_POINTS);
        final int count = Math.min(info.size(), last + 1);
        final int span = (last + 1) / count;
        for (int i = 0; i < count; i++) {
            final int from = i * span;
            final int to = i == count - 1 ? last : from + span - 1;
            fill(labels, from, to, styles.cardLabel());
            fill(values, from, to, styles.cardValue());
            labels.getCell(from).setCellValue(info.get(i).label());
            values.getCell(from).setCellValue(info.get(i).value());
            merge(first, first, from, to);
            merge(first + 1, first + 1, from, to);
        }
    }

    private SXSSFRow row(final int index, final float points) {
        final SXSSFRow created = sheet.createRow(index);
        created.setHeightInPoints(points);
        return created;
    }

    private static void fill(final SXSSFRow row, final int from, final int to,
                             final CellStyle style) {
        for (int c = from; c <= to; c++) {
            final SXSSFCell cell = row.getCell(c) == null
                    ? row.createCell(c) : row.getCell(c);
            cell.setCellStyle(style);
        }
    }

    // POI refuses a merged region of a single cell.
    private void merge(final int firstRow, final int lastRow,
                       final int firstCol, final int lastCol) {
        if (firstRow != lastRow || firstCol != lastCol) {
            sheet.addMergedRegion(new CellRangeAddress(firstRow, lastRow,
                    firstCol, lastCol));
        }
    }

    // The logo over the brand line; an unreadable one is left out.
    private void placeLogo(final String dataUrl) {
        final Matcher matcher = dataUrl == null
                ? null : LOGO_DATA_URL.matcher(dataUrl);
        if (matcher == null || !matcher.matches()) {
            return;
        }
        try {
            final byte[] bytes = Base64.getDecoder()
                    .decode(matcher.group(BYTES_GROUP));
            final BufferedImage image = ImageIO.read(
                    new ByteArrayInputStream(bytes));
            if (image != null && image.getHeight() > 0) {
                draw(bytes, image, "png".equals(matcher.group(FORMAT_GROUP)));
            }
        } catch (IOException | RuntimeException unreadableLogo) {
            log.debug("The logo of the report could not be drawn",
                    unreadableLogo);
        }
    }

    private void draw(final byte[] bytes, final BufferedImage image,
                      final boolean png) {
        final int width = Math.min(LOGO_MAX_WIDTH_PX,
                image.getWidth() * LOGO_HEIGHT_PX / image.getHeight());
        final int picture = workbook.addPicture(bytes, png
                ? Workbook.PICTURE_TYPE_PNG : Workbook.PICTURE_TYPE_JPEG);
        final Drawing<?> drawing = sheet.createDrawingPatriarch();
        drawing.createPicture(anchor(width), picture);
    }

    // Starts in the corner of the first row and ends over the second.
    private static ClientAnchor anchor(final int widthPx) {
        final int firstRowPx = (int) (BRAND_ROW_POINTS * PX_PER_POINT);
        final XSSFClientAnchor anchor = new XSSFClientAnchor(
                0, Units.pixelToEMU(LOGO_TOP_PX), Units.pixelToEMU(widthPx),
                Units.pixelToEMU(LOGO_TOP_PX + LOGO_HEIGHT_PX - firstRowPx),
                0, 0, 0, 1);
        anchor.setAnchorType(ClientAnchor.AnchorType.DONT_MOVE_AND_RESIZE);
        return anchor;
    }
}
