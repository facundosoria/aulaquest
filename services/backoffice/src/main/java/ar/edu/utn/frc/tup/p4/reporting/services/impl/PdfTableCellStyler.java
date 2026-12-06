package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportReportMeta;
import com.lowagie.text.Font;
import com.lowagie.text.FontFactory;
import com.lowagie.text.pdf.PdfPTable;

import java.awt.Color;
import java.util.Set;

/**
 * Applies optional PDF table column widths, unbroken token wrapping and
 * semantic foreground accents derived from {@link ExportReportMeta}.
 */
final class PdfTableCellStyler {

    /** Semantic green used for active, open and calibrated statuses. */
    private static final Color ACCENT_ACTIVE_COLOR = new Color(4, 120, 87);

    /** Semantic amber used for draft, pending and opening statuses. */
    private static final Color ACCENT_WARN_COLOR = new Color(180, 83, 9);

    /** Em dash cell value treated as muted when semantic accents are active. */
    private static final String EM_DASH = "—";

    /** Separator between AI activity state and calibration label. */
    private static final String AI_PART_SEPARATOR = " · ";

    /** Base font for regular data cells. */
    private final Font baseFont;

    /** Green bold font for positive status values. */
    private final Font activeFont;

    /** Amber bold font for warning status values. */
    private final Font warnFont;

    /** Muted grey font for inactive or closed values. */
    private final Font mutedFont;

    /** Unbroken token threshold over which soft line breaks are inserted. */
    private final int wrapTokensAt;

    /** Whether semantic foreground tinting is enabled. */
    private final boolean semanticAccents;

    /** Localized exact cell texts highlighted in semantic green. */
    private final Set<String> activeTexts;

    /** Localized exact cell texts highlighted in semantic amber. */
    private final Set<String> warnTexts;

    /** Localized exact cell texts dimmed to muted grey. */
    private final Set<String> mutedTexts;

    /** Localized prefix matching open enrollment windows. */
    private final String openPrefix;

    /** Localized prefix matching scheduled future enrollment openings. */
    private final String openingPrefix;

    /** Localized prefix matching closed enrollment windows. */
    private final String closedPrefix;

    private PdfTableCellStyler(final float fontSize,
                               final int maxTokenLen,
                               final boolean useAccents,
                               final ReportTexts texts) {
        this.baseFont = FontFactory.getFont(
                FontFactory.HELVETICA, fontSize, Color.BLACK);
        this.activeFont = FontFactory.getFont(
                FontFactory.HELVETICA_BOLD, fontSize, ACCENT_ACTIVE_COLOR);
        this.warnFont = FontFactory.getFont(
                FontFactory.HELVETICA_BOLD, fontSize, ACCENT_WARN_COLOR);
        this.mutedFont = FontFactory.getFont(
                FontFactory.HELVETICA, fontSize, PdfStyle.MUTED_TEXT_COLOR);
        this.wrapTokensAt = maxTokenLen;
        this.semanticAccents = useAccents;
        final String aiPrefix = texts.get("cell.ai.active_prefix") + AI_PART_SEPARATOR;
        this.activeTexts = Set.of(
                texts.get("cell.status.active"),
                aiPrefix + texts.get("cell.calibration.approved"));
        this.warnTexts = Set.of(
                texts.get("cell.status.draft"),
                aiPrefix + texts.get("cell.calibration.pending"),
                aiPrefix + texts.get("cell.calibration.uncalibrated"),
                aiPrefix + texts.get("cell.calibration.rejected"));
        this.mutedTexts = Set.of(
                texts.get("cell.status.archived"),
                texts.get("cell.ai.disabled"),
                texts.get("kpi.enrollment.none"),
                EM_DASH);
        this.openPrefix = texts.get("cell.enrollment.open_prefix");
        this.openingPrefix = texts.get("cell.enrollment.opening_prefix");
        this.closedPrefix = texts.get("cell.enrollment.closed_prefix");
    }

    /** Creates cell styling rules for a PDF table from optional metadata.
     * @param meta report metadata holding wrap/accent flags, or null
     * @param fontSize base table body font size in points
     * @return configured styler instance */
    static PdfTableCellStyler from(final ExportReportMeta meta,
                                   final float fontSize) {
        if (meta == null) {
            return new PdfTableCellStyler(fontSize, 0, false,
                    ReportTexts.of(ReportTexts.DEFAULT_LANGUAGE));
        }
        return new PdfTableCellStyler(
                fontSize, meta.wrapTokensAt(), meta.semanticAccents(),
                ReportTexts.of(meta.language()));
    }

    /** Applies custom relative column weights if matching the table count.
     * @param table OpenPDF table target
     * @param meta report metadata carrying optional weights, or null
     * @param columnCount number of table columns */
    static void applyColumnWidths(final PdfPTable table,
                                  final ExportReportMeta meta,
                                  final int columnCount) {
        if (meta == null || meta.columnWidths().size() != columnCount) {
            return;
        }
        final float[] widths = new float[columnCount];
        for (int i = 0; i < columnCount; i++) {
            widths[i] = meta.columnWidths().get(i);
        }
        table.setWidths(widths);
    }

    /** Wraps long unbroken alphanumeric segments when token limit is active.
     * @param text normalized cell value
     * @return value ready for PDF cell phrasing */
    String formatText(final String text) {
        if (wrapTokensAt <= 0 || text.length() <= wrapTokensAt) {
            return text;
        }
        final StringBuilder wrapped = new StringBuilder(text.length());
        int run = 0;
        int index = 0;
        while (index < text.length()) {
            final int cp = text.codePointAt(index);
            final int charCount = Character.charCount(cp);
            if (isBreakBoundary(cp)) {
                wrapped.appendCodePoint(cp);
                run = 0;
                index += charCount;
                continue;
            }
            if (run == wrapTokensAt) {
                wrapped.append('\n');
                run = 0;
            }
            wrapped.appendCodePoint(cp);
            run++;
            index += charCount;
        }
        return wrapped.toString();
    }

    /** Chooses the display font matching optional semantic status tinting.
     * @param value formatted cell string
     * @return appropriate OpenPDF font */
    Font fontFor(final String value) {
        if (!semanticAccents) {
            return baseFont;
        }
        if (activeTexts.contains(value) || value.startsWith(openPrefix)) {
            return activeFont;
        }
        if (warnTexts.contains(value) || value.startsWith(openingPrefix)) {
            return warnFont;
        }
        if (mutedTexts.contains(value) || value.startsWith(closedPrefix)) {
            return mutedFont;
        }
        return baseFont;
    }

    private static boolean isBreakBoundary(final int codePoint) {
        return Character.isWhitespace(codePoint)
                || codePoint == '-' || codePoint == '_' || codePoint == '/';
    }
}
