package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import java.awt.Color;

/**
 * Colors and widths shared by the pieces of a PDF report: the table, the
 * cover and the footer.
 */
final class PdfStyle {

    /** Width of a table or a band, as a percentage of the page. */
    static final float FULL_WIDTH = 100f;

    /** Background of the table headers and of the card of facts. */
    static final Color HEADER_BACKGROUND = new Color(240, 244, 248);

    /** Text color of the table headers. */
    static final Color HEADER_TEXT_COLOR = new Color(30, 41, 59);

    /** Border color of the table and of the card of facts. */
    static final Color BORDER_COLOR = new Color(203, 213, 225);

    /** Secondary text: the description, the labels and the footer. */
    static final Color MUTED_TEXT_COLOR = new Color(100, 116, 139);

    /** Color of the report title and of the values of the card. */
    static final Color TITLE_COLOR = new Color(15, 23, 42);

    /** Rule under the page header and above the footer. */
    static final Color RULE_COLOR = new Color(71, 85, 105);

    private PdfStyle() {
        // Constants only: nothing to build.
    }
}
