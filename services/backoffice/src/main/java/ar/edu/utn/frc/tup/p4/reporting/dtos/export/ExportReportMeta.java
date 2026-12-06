package ar.edu.utn.frc.tup.p4.reporting.dtos.export;

import java.util.List;
import java.util.Objects;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.ToString;
import lombok.experimental.Accessors;

/**
 * What a report says about itself. Not a wire DTO: only the PDF draws it.
 * Immutable; the accessors are fluent ({@code title()}).
 */
@Getter
@Accessors(fluent = true)
@EqualsAndHashCode
@ToString
public final class ExportReportMeta {

    /** Name of the report. */
    private final String title;

    /** One sentence on what the report holds. */
    private final String description;

    /** Name and logo of the organization. */
    private final Organization organization;

    /** Generation date and time, formatted, for the footer. */
    private final String generatedAt;

    /** Labelled facts of this run, in the order they are shown. */
    private final List<Item> info;

    /** Short name of the sheet of a spreadsheet, or empty. */
    private final String sheetName;

    /** Note shown under the table of a spreadsheet, or empty. */
    private final String note;

    /** Language of the texts around the table: es, en or pt. */
    private final String language;

    /** Optional institutional subtitle below description, or empty. */
    private final String subtitle;

    /** Optional second row of KPI cards below {@link #info}, or empty. */
    private final List<Item> secondaryInfo;

    /** Optional relative PDF column weights, or empty. */
    private final List<Float> columnWidths;

    /** Unbroken token length before soft breaks in PDF cells, or 0. */
    private final int wrapTokensAt;

    /** Whether status/AI cells use semantic emphasis in PDF output. */
    private final boolean semanticAccents;

    /** Whether a diagonal organization-name watermark is drawn in PDF output. */
    private final boolean watermark;

    /** How the table of a PDF report is drawn; the classic grid by default. */
    private final PdfTableLayout tableLayout;

    private ExportReportMeta(final Spec spec) {
        this.title = spec.title;
        this.description = spec.description;
        this.organization = spec.organization;
        this.generatedAt = spec.generatedAt;
        this.info = spec.info;
        this.sheetName = spec.sheetName;
        this.note = spec.note;
        this.language = spec.language;
        this.subtitle = spec.subtitle;
        this.secondaryInfo = spec.secondaryInfo;
        this.columnWidths = spec.columnWidths;
        this.wrapTokensAt = spec.wrapTokensAt;
        this.semanticAccents = spec.semanticAccents;
        this.watermark = spec.watermark;
        this.tableLayout = spec.tableLayout;
    }

    /**
     * Builds initial report metadata, defaulting optional parts to empty.
     * @param reportTitle name of the report
     * @param reportDescription one sentence on what the report holds
     * @param reportOrganization name and logo of the organization
     * @param generated generation date and time, formatted
     * @param facts labelled facts of this run
     */
    public ExportReportMeta(final String reportTitle,
                            final String reportDescription,
                            final Organization reportOrganization,
                            final String generated,
                            final List<Item> facts) {
        this(new Spec(
                orEmpty(reportTitle),
                orEmpty(reportDescription),
                Objects.requireNonNullElse(reportOrganization,
                        Organization.NONE),
                orEmpty(generated),
                List.copyOf(Objects.requireNonNullElse(facts, List.of()))));
    }

    /**
     * The same report with the sheet name and the note of a spreadsheet.
     *
     * @param sheet short name of the sheet, or null
     * @param footnote note under the table, "Label: text", or null
     * @return a copy that carries them
     */
    public ExportReportMeta withSheet(final String sheet,
                                      final String footnote) {
        final Spec copy = toSpec();
        copy.sheetName = orEmpty(sheet);
        copy.note = orEmpty(footnote);
        return new ExportReportMeta(copy);
    }

    /**
     * The same report with the language of the texts around its table.
     *
     * @param lang es, en or pt
     * @return a copy that carries it
     */
    public ExportReportMeta withLanguage(final String lang) {
        final Spec copy = toSpec();
        copy.language = lang;
        return new ExportReportMeta(copy);
    }

    /**
     * Replaces the primary KPI card list shown on the cover.
     *
     * @param facts labelled KPI items for the first row
     * @return a copy with updated primary cards
     */
    public ExportReportMeta withInfo(final List<Item> facts) {
        final Spec copy = toSpec();
        copy.info = List.copyOf(Objects.requireNonNullElse(facts, List.of()));
        return new ExportReportMeta(copy);
    }

    /**
     * Attaches an institutional subtitle rendered under description.
     *
     * @param contextSubtitle contextual line, or empty when absent
     * @return a copy with subtitle set
     */
    public ExportReportMeta withSubtitle(final String contextSubtitle) {
        final Spec copy = toSpec();
        copy.subtitle = orEmpty(contextSubtitle);
        return new ExportReportMeta(copy);
    }

    /**
     * Attaches a second row of KPI cards under the primary row.
     *
     * @param cards labelled KPI items for the second row
     * @return a copy with secondary cards set
     */
    public ExportReportMeta withSecondaryInfo(final List<Item> cards) {
        final Spec copy = toSpec();
        copy.secondaryInfo = List.copyOf(
                Objects.requireNonNullElse(cards, List.of()));
        return new ExportReportMeta(copy);
    }

    /**
     * Configures optional PDF column weights, wrapping and accents.
     *
     * @param widths relative column weights, or empty
     * @param maxTokenLength soft-wrap threshold for long tokens, or 0
     * @param useSemanticAccents true to tint status/AI text in PDF
     * @return a copy with table formatting configured
     */
    public ExportReportMeta withTableFormatting(
            final List<Float> widths,
            final int maxTokenLength,
            final boolean useSemanticAccents) {
        final Spec copy = toSpec();
        copy.columnWidths = List.copyOf(
                Objects.requireNonNullElse(widths, List.of()));
        copy.wrapTokensAt = Math.max(maxTokenLength, 0);
        copy.semanticAccents = useSemanticAccents;
        return new ExportReportMeta(copy);
    }

    /**
     * Updates the formatted generation timestamp shown in the footer.
     *
     * @param formattedGeneratedAt formatted generation date and time
     * @return a copy with the updated timestamp
     */
    public ExportReportMeta withGeneratedAt(final String formattedGeneratedAt) {
        final Spec copy = toSpec();
        copy.generatedAt = orEmpty(formattedGeneratedAt);
        return new ExportReportMeta(copy);
    }

    /**
     * Enables or disables the diagonal organization watermark on PDF pages.
     *
     * @param enableWatermark true to draw the watermark
     * @return a copy with watermark setting updated
     */
    public ExportReportMeta withWatermark(final boolean enableWatermark) {
        final Spec copy = toSpec();
        copy.watermark = enableWatermark;
        return new ExportReportMeta(copy);
    }

    /**
     * The same report with the layout of its PDF table.
     *
     * @param layout how the table is drawn, or null for the classic grid
     * @return a copy with the layout
     */
    public ExportReportMeta withTableLayout(final PdfTableLayout layout) {
        final Spec copy = toSpec();
        copy.tableLayout = Objects.requireNonNullElse(layout, PdfTableLayout.CLASSIC);
        return new ExportReportMeta(copy);
    }

    private Spec toSpec() {
        final Spec copy = new Spec(title, description, organization,
                generatedAt, info);
        copy.sheetName = sheetName;
        copy.note = note;
        copy.language = language;
        copy.subtitle = subtitle;
        copy.secondaryInfo = secondaryInfo;
        copy.columnWidths = columnWidths;
        copy.wrapTokensAt = wrapTokensAt;
        copy.semanticAccents = semanticAccents;
        copy.watermark = watermark;
        copy.tableLayout = tableLayout;
        return copy;
    }

    /** Mutable spec copying fields into immutable {@link ExportReportMeta}. */
    private static final class Spec {

        /** Name of the report. */
        private final String title;

        /** One sentence on what the report holds. */
        private final String description;

        /** Name and logo of the organization. */
        private final Organization organization;

        /** Formatted generation timestamp. */
        private String generatedAt;

        /** First row KPI cards. */
        private List<Item> info;

        /** Worksheet name for spreadsheet exports. */
        private String sheetName = "";

        /** Footnote below spreadsheet table. */
        private String note = "";

        /** Selected report language code. */
        private String language = "es";

        /** Optional institutional subtitle. */
        private String subtitle = "";

        /** Optional second row KPI cards. */
        private List<Item> secondaryInfo = List.of();

        /** Optional PDF table column weights. */
        private List<Float> columnWidths = List.of();

        /** Optional unbroken token wrap limit. */
        private int wrapTokensAt;

        /** Whether PDF status/AI text gets semantic colors. */
        private boolean semanticAccents;

        /** Whether PDF pages carry the diagonal organization watermark. */
        private boolean watermark;

        /** Layout of the PDF table. */
        private PdfTableLayout tableLayout = PdfTableLayout.CLASSIC;

        private Spec(final String titleValue,
                     final String descriptionValue,
                     final Organization organizationValue,
                     final String generatedAtValue,
                     final List<Item> infoValue) {
            this.title = titleValue;
            this.description = descriptionValue;
            this.organization = organizationValue;
            this.generatedAt = generatedAtValue;
            this.info = infoValue;
        }
    }

    private static String orEmpty(final String text) {
        return Objects.requireNonNullElse(text, "");
    }

    /**
     * The organization a report belongs to, as its header shows it. Either
     * part is null when it is not known. Immutable.
     */
    @Getter
    @Accessors(fluent = true)
    @EqualsAndHashCode
    @ToString
    public static final class Organization {

        /** An organization of which nothing is known. */
        public static final Organization NONE = new Organization(null, null);

        /** Name the organization shows to its users, or null. */
        private final String name;

        /** Logo as a base64 data URL, or null. */
        private final String logoDataUrl;

        /**
         * Builds the organization of a report.
         *
         * @param organizationName name the organization shows, or null
         * @param logo logo as a base64 data URL, or null
         */
        public Organization(final String organizationName, final String logo) {
            this.name = organizationName;
            this.logoDataUrl = logo;
        }
    }

    /** One labelled fact of a report run. Immutable. */
    @Getter
    @Accessors(fluent = true)
    @EqualsAndHashCode
    @ToString
    public static final class Item {

        /** What the fact is, e.g. "Total de alumnos". */
        private final String label;

        /** The fact, already formatted as text. */
        private final String value;

        /**
         * A fact always has both texts.
         *
         * @param factLabel what the fact is
         * @param factValue the fact, already formatted as text
         */
        public Item(final String factLabel, final String factValue) {
            this.label = Objects.requireNonNullElse(factLabel, "");
            this.value = Objects.requireNonNullElse(factValue, "");
        }
    }
}
