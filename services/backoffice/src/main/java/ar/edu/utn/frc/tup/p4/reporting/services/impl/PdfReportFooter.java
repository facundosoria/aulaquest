package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportReportMeta;
import com.lowagie.text.Document;
import com.lowagie.text.DocumentException;
import com.lowagie.text.Element;
import com.lowagie.text.ExceptionConverter;
import com.lowagie.text.pdf.BaseFont;
import com.lowagie.text.pdf.PdfContentByte;
import com.lowagie.text.pdf.PdfGState;
import com.lowagie.text.pdf.PdfPageEventHelper;
import com.lowagie.text.pdf.PdfTemplate;
import com.lowagie.text.pdf.PdfWriter;

import java.io.IOException;
import java.util.Locale;

/**
 * Draws the footer of every PDF page (title on the left, date and page count
 * on the right) plus an optional diagonal organization-name watermark when
 * enabled by {@link ExportReportMeta#watermark()}.
 */
final class PdfReportFooter extends PdfPageEventHelper {

    /** Font size of the footer. */
    private static final float FONT_SIZE = 8f;

    /** Distance from the bottom edge to the footer line, in points. */
    private static final float RULE_Y = 36f;

    /** Distance from the bottom edge to the footer text, in points. */
    private static final float TEXT_Y = 24f;

    /** Room reserved for the total number of pages, in points. */
    private static final float TOTAL_WIDTH = 18f;

    /** Height of the template that holds the total, in points. */
    private static final float TOTAL_HEIGHT = 12f;

    /** Gap between "de" and the total number of pages, in points. */
    private static final float TOTAL_GAP = 2f;

    /** Default font size of the diagonal organization watermark, in points. */
    private static final float WATERMARK_FONT_SIZE = 21f;

    /** Minimum scaled font size for very long organization names, in points. */
    private static final float WATERMARK_MIN_FONT_SIZE = 6f;

    /** Fill opacity of the diagonal organization watermark. */
    private static final float WATERMARK_OPACITY = 0.07f;

    /** Counter-clockwise rotation of the diagonal watermark, in degrees. */
    private static final float WATERMARK_ANGLE_DEG = 20f;

    /** Maximum width of the watermark relative to printable page width. */
    private static final float WATERMARK_WIDTH_RATIO = 0.80f;

    /** Vertical center of the watermark on page 1, away from cover cards. */
    private static final float WATERMARK_FIRST_PAGE_Y_RATIO = 0.35f;

    /** Half divisor used to compute page center coordinates. */
    private static final float CENTER_DIVISOR = 2f;

    /** Suffix appended when long watermark text must be truncated to fit width. */
    private static final String WATERMARK_ELLIPSIS = "...";

    /** What the report says about itself: title and generation date. */
    private final ExportReportMeta meta;

    /** Holds the total number of pages, written when the document closes. */
    private PdfTemplate totalPages;

    /** Font of the footer text. */
    private BaseFont baseFont;

    /** Bold font of the diagonal organization watermark. */
    private BaseFont watermarkFont;

    PdfReportFooter(final ExportReportMeta reportMeta) {
        this.meta = reportMeta;
    }

    @Override
    public void onOpenDocument(final PdfWriter writer,
                               final Document document) {
        try {
            baseFont = BaseFont.createFont(BaseFont.HELVETICA,
                    BaseFont.WINANSI, BaseFont.NOT_EMBEDDED);
            watermarkFont = BaseFont.createFont(BaseFont.HELVETICA_BOLD,
                    BaseFont.WINANSI, BaseFont.NOT_EMBEDDED);
        } catch (DocumentException | IOException e) {
            throw new ExceptionConverter(e);
        }
        totalPages = writer.getDirectContent()
                .createTemplate(TOTAL_WIDTH, TOTAL_HEIGHT);
    }

    @Override
    public void onEndPage(final PdfWriter writer, final Document document) {
        if (meta.watermark()) {
            drawWatermark(writer, document);
        }
        final PdfContentByte canvas = writer.getDirectContent();
        canvas.saveState();
        canvas.setColorStroke(PdfStyle.RULE_COLOR);
        canvas.moveTo(document.left(), RULE_Y);
        canvas.lineTo(document.right(), RULE_Y);
        canvas.stroke();
        canvas.setColorFill(PdfStyle.MUTED_TEXT_COLOR);
        canvas.beginText();
        canvas.setFontAndSize(baseFont, FONT_SIZE);
        canvas.showTextAligned(Element.ALIGN_LEFT, meta.title(),
                document.left(), TEXT_Y, 0);
        final float totalX = document.right() - TOTAL_WIDTH;
        canvas.showTextAligned(Element.ALIGN_RIGHT,
                rightText(writer.getPageNumber()), totalX, TEXT_Y, 0);
        canvas.endText();
        canvas.addTemplate(totalPages, totalX + TOTAL_GAP, TEXT_Y);
        canvas.restoreState();
    }

    private void drawWatermark(final PdfWriter writer, final Document document) {
        if (meta == null || meta.organization() == null
                || meta.organization().name() == null
                || meta.organization().name().isBlank()) {
            return;
        }
        final String rawText = meta.organization().name().trim().toUpperCase(Locale.ROOT);
        final float availableWidth = (document.right() - document.left()) * WATERMARK_WIDTH_RATIO;
        final float fontSize = fitWatermarkFontSize(rawText, availableWidth);
        final String text = fitWatermarkText(rawText, fontSize, availableWidth);
        final float centerX = (document.left() + document.right()) / CENTER_DIVISOR;
        final float centerY = writer.getPageNumber() == 1
                ? document.bottom() + (document.top() - document.bottom()) * WATERMARK_FIRST_PAGE_Y_RATIO
                : (document.bottom() + document.top()) / CENTER_DIVISOR;
        final PdfContentByte underCanvas = writer.getDirectContentUnder();
        underCanvas.saveState();
        final PdfGState state = new PdfGState();
        state.setFillOpacity(WATERMARK_OPACITY);
        underCanvas.setGState(state);
        underCanvas.setColorFill(PdfStyle.RULE_COLOR);
        underCanvas.beginText();
        underCanvas.setFontAndSize(watermarkFont, fontSize);
        underCanvas.showTextAligned(Element.ALIGN_CENTER, text, centerX, centerY, WATERMARK_ANGLE_DEG);
        underCanvas.endText();
        underCanvas.restoreState();
    }

    private float fitWatermarkFontSize(final String text, final float availableWidth) {
        final float defaultWidth = watermarkFont.getWidthPoint(text, WATERMARK_FONT_SIZE);
        if (defaultWidth <= availableWidth || defaultWidth <= 0f) {
            return WATERMARK_FONT_SIZE;
        }
        final float scaled = WATERMARK_FONT_SIZE * (availableWidth / defaultWidth);
        return Math.max(WATERMARK_MIN_FONT_SIZE, scaled);
    }

    private String fitWatermarkText(final String text, final float fontSize, final float availableWidth) {
        if (watermarkFont.getWidthPoint(text, fontSize) <= availableWidth) {
            return text;
        }
        int end = text.length();
        while (end > 1 && watermarkFont.getWidthPoint(
                text.substring(0, end) + WATERMARK_ELLIPSIS, fontSize) > availableWidth) {
            end--;
        }
        return text.substring(0, end) + WATERMARK_ELLIPSIS;
    }

    @Override
    public void onCloseDocument(final PdfWriter writer,
                                final Document document) {
        totalPages.beginText();
        totalPages.setFontAndSize(baseFont, FONT_SIZE);
        totalPages.setColorFill(PdfStyle.MUTED_TEXT_COLOR);
        totalPages.setTextMatrix(0, 0);
        totalPages.showText(String.valueOf(writer.getPageNumber() - 1));
        totalPages.endText();
    }

    // "Generado el <date>   |   Pág. N de"; the total goes after it.
    private String rightText(final int page) {
        final ReportTexts texts = ReportTexts.of(meta.language());
        final String generated = meta.generatedAt().isBlank() ? ""
                : texts.get("footer.generated") + " " + meta.generatedAt()
                + "   |   ";
        return generated + texts.get("footer.page") + " " + page + " "
                + texts.get("footer.of");
    }
}
