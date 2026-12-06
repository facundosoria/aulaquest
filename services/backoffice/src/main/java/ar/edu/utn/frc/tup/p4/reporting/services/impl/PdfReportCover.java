package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportReportMeta;
import com.lowagie.text.Document;
import com.lowagie.text.Element;
import com.lowagie.text.Font;
import com.lowagie.text.FontFactory;
import com.lowagie.text.Image;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.Rectangle;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;

import java.io.IOException;
import java.util.Base64;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The top of the first page of a PDF report: a header with the logo, then
 * the title, the description and a card with the facts of the run. Only a
 * PNG logo is drawn, because OpenPDF cannot read SVG or WebP: any other
 * logo leaves the header without image instead of failing the report.
 */
final class PdfReportCover {

    /** Font size of the report title. */
    private static final float TITLE_FONT_SIZE = 20f;

    /** Font size of the report description. */
    private static final float DESCRIPTION_FONT_SIZE = 11f;

    /** Font size of the word at the right of the page header. */
    private static final float BRAND_FONT_SIZE = 13f;

    /** Font size of the label of a fact of the run. */
    private static final float LABEL_FONT_SIZE = 9f;

    /** Font size of the value of a fact of the run. */
    private static final float VALUE_FONT_SIZE = 12f;

    /** Padding under the page header, in points. */
    private static final float HEADER_PADDING = 6f;

    /** Padding of a fact of the run, in points. */
    private static final float INFO_PADDING = 10f;

    /** Tallest the logo is drawn, in points. */
    private static final float LOGO_MAX_HEIGHT = 36f;

    /** Widest the logo is drawn, in points. */
    private static final float LOGO_MAX_WIDTH = 160f;

    /** Subtitle font size rendered below the description. */
    private static final float SUBTITLE_FONT_SIZE = 9f;

    /** Compact card label font size when four or more KPI cards appear. */
    private static final float COMPACT_LABEL_FONT_SIZE = 8f;

    /** Compact card value font size when four or more KPI cards appear. */
    private static final float COMPACT_VALUE_FONT_SIZE = 10f;

    /** Compact padding for denser KPI grids, in points. */
    private static final float COMPACT_INFO_PADDING = 7f;

    /** Line leading for the optional subtitle paragraph, in points. */
    private static final float SUBTITLE_LEADING = 14f;

    /** Spacing between primary and secondary KPI rows, in points. */
    private static final float SECONDARY_CARD_SPACE_AFTER = 4f;

    /** Card count threshold at which compact card sizing activates. */
    private static final int COMPACT_THRESHOLD = 4;

    /** Space between the page header and the title, in points. */
    private static final float TITLE_SPACE_BEFORE = 16f;

    /** Space between the description and the card, in points. */
    private static final float DESCRIPTION_SPACE_AFTER = 10f;

    /** Space under the card of facts, in points. */
    private static final float CARD_SPACE_AFTER = 6f;

    /** Logo as the system setting stores it: a base64 data URL. */
    private static final Pattern LOGO_DATA_URL =
            Pattern.compile("^data:image/([a-z+]+);base64,([A-Za-z0-9+/=]+)$");

    private PdfReportCover() {
        // Static pieces only: nothing to build.
    }

    /**
     * Adds the cover to the document.
     * @param document open document, still on its first page
     * @param meta what the report says about itself
     */
    static void add(final Document document, final ExportReportMeta meta) {
        document.add(buildPageHeader(meta));
        document.add(buildTitleBlock(meta));
        final boolean hasSecondary = !meta.secondaryInfo().isEmpty();
        final boolean compact = hasSecondary
                || meta.info().size() >= COMPACT_THRESHOLD;
        if (!meta.info().isEmpty()) {
            final PdfPTable card = buildInfoCard(meta.info(), compact);
            card.setSpacingAfter(hasSecondary
                    ? SECONDARY_CARD_SPACE_AFTER : CARD_SPACE_AFTER);
            document.add(card);
        }
        if (hasSecondary) {
            final PdfPTable secondary =
                    buildInfoCard(meta.secondaryInfo(), true);
            secondary.setSpacingAfter(CARD_SPACE_AFTER);
            document.add(secondary);
        }
    }

    private static PdfPTable buildPageHeader(final ExportReportMeta meta) {
        final PdfPTable header = new PdfPTable(2);
        header.setWidthPercentage(PdfStyle.FULL_WIDTH);
        final PdfPCell left = new PdfPCell();
        styleHeaderCell(left);
        final Image logo = decodeLogo(meta.organization().logoDataUrl());
        if (logo != null) {
            logo.scaleToFit(LOGO_MAX_WIDTH, LOGO_MAX_HEIGHT);
            left.addElement(logo);
        }
        header.addCell(left);
        final PdfPCell right = new PdfPCell(new Phrase(headerText(meta),
                FontFactory.getFont(FontFactory.HELVETICA, BRAND_FONT_SIZE,
                        PdfStyle.MUTED_TEXT_COLOR)));
        styleHeaderCell(right);
        right.setHorizontalAlignment(Element.ALIGN_RIGHT);
        right.setVerticalAlignment(Element.ALIGN_MIDDLE);
        header.addCell(right);
        return header;
    }

    // "<organization>   |   Reporte", or just "Reporte" without a name.
    private static String headerText(final ExportReportMeta meta) {
        final String name = meta.organization().name();
        final String word = ReportTexts.of(meta.language()).get("brand.word");
        return name == null || name.isBlank()
                ? word : name + "   |   " + word;
    }

    private static void styleHeaderCell(final PdfPCell cell) {
        cell.setBorder(Rectangle.BOTTOM);
        cell.setBorderColor(PdfStyle.RULE_COLOR);
        cell.setPaddingBottom(HEADER_PADDING);
    }

    // Title and description share one borderless cell: its padding gives
    // the spacing, so no paragraph has to be kept in a variable.
    private static PdfPTable buildTitleBlock(final ExportReportMeta meta) {
        final PdfPCell cell = new PdfPCell();
        cell.setBorder(Rectangle.NO_BORDER);
        cell.setPaddingLeft(0f);
        cell.setPaddingTop(TITLE_SPACE_BEFORE);
        cell.setPaddingBottom(DESCRIPTION_SPACE_AFTER);
        cell.addElement(new Paragraph(meta.title(), FontFactory.getFont(
                FontFactory.HELVETICA_BOLD, TITLE_FONT_SIZE,
                PdfStyle.TITLE_COLOR)));
        if (!meta.description().isBlank()) {
            cell.addElement(new Paragraph(meta.description(),
                    FontFactory.getFont(FontFactory.HELVETICA,
                            DESCRIPTION_FONT_SIZE, PdfStyle.MUTED_TEXT_COLOR)));
        }
        if (!meta.subtitle().isBlank()) {
            cell.addElement(new Paragraph(SUBTITLE_LEADING, meta.subtitle(),
                    FontFactory.getFont(FontFactory.HELVETICA,
                            SUBTITLE_FONT_SIZE, PdfStyle.RULE_COLOR)));
        }
        final PdfPTable block = new PdfPTable(1);
        block.setWidthPercentage(PdfStyle.FULL_WIDTH);
        block.addCell(cell);
        return block;
    }

    // One cell per fact, label above value, all inside one tinted band.
    private static PdfPTable buildInfoCard(
            final List<ExportReportMeta.Item> info, final boolean compact) {
        final PdfPTable card = new PdfPTable(info.size());
        card.setWidthPercentage(PdfStyle.FULL_WIDTH);
        final Font labelFont = FontFactory.getFont(FontFactory.HELVETICA,
                compact ? COMPACT_LABEL_FONT_SIZE : LABEL_FONT_SIZE,
                PdfStyle.MUTED_TEXT_COLOR);
        final Font valueFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD,
                compact ? COMPACT_VALUE_FONT_SIZE : VALUE_FONT_SIZE,
                PdfStyle.TITLE_COLOR);
        final float padding = compact ? COMPACT_INFO_PADDING : INFO_PADDING;
        for (ExportReportMeta.Item item : info) {
            card.addCell(infoCell(item, labelFont, valueFont, padding));
        }
        return card;
    }

    private static PdfPCell infoCell(final ExportReportMeta.Item item,
                                     final Font labelFont,
                                     final Font valueFont,
                                     final float padding) {
        final PdfPCell cell = new PdfPCell();
        cell.addElement(new Paragraph(item.label(), labelFont));
        cell.addElement(new Paragraph(item.value(), valueFont));
        cell.setBackgroundColor(PdfStyle.HEADER_BACKGROUND);
        cell.setBorderColor(PdfStyle.BORDER_COLOR);
        cell.setPadding(padding);
        return cell;
    }

    // The PNG of the logo, or null when there is none or OpenPDF cannot
    // read it (SVG, WebP, a broken image).
    private static Image decodeLogo(final String dataUrl) {
        if (dataUrl == null) {
            return null;
        }
        final Matcher matcher = LOGO_DATA_URL.matcher(dataUrl);
        if (!matcher.matches()) {
            return null;
        }
        try {
            return Image.getInstance(
                    Base64.getDecoder().decode(matcher.group(2)));
        } catch (IOException | RuntimeException unreadableLogo) {
            return null;
        }
    }
}
