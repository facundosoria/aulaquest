package ar.edu.utn.frc.tup.p4.reporting.dtos.export;

import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.ToString;
import lombok.experimental.Accessors;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * How the table of a PDF report is drawn: the classic grid, or the readable
 * layout with banded rows, numbers to the right, proportional columns and
 * colored states. It only changes the PDF, never the data of the export.
 * Not a wire DTO: it never travels over HTTP nor Kafka.
 */
@Getter
@Accessors(fluent = true)
@EqualsAndHashCode
@ToString
public final class PdfTableLayout {

    /** No column tells repetitions: every row is drawn. */
    public static final int NO_REPEAT_COUNT = -1;

    /** The plain grid every report used before the readable layout. */
    public static final PdfTableLayout CLASSIC = new PdfTableLayout(false);

    /** Whether the readable layout is used. */
    private final boolean readable;

    /** Relative width of each column, by header index; used when complete. */
    private final List<Float> columnWeights;

    /** Zero-based columns drawn aligned to the right. */
    private final Set<Integer> numericColumns;

    /** Zero-based columns left out of the PDF: the cover already says them. */
    private final Set<Integer> hiddenColumns;

    /** Whether a column with no text in any row is left out. */
    private final boolean hideEmptyColumns;

    /** Column that tells how many identical rows were joined, or -1. */
    private final int repeatCountColumn;

    /** Exact cell texts drawn with a color, e.g. a high risk in red. */
    private final Map<String, CellTone> tones;

    /** Color of a cell that tells a state. */
    public enum CellTone {
        /** A good state, e.g. a low risk: green. */
        POSITIVE,
        /** A state to watch, e.g. a medium risk: amber. */
        WARNING,
        /** A state that needs action, e.g. a high risk: red. */
        DANGER,
        /** A state that says little, e.g. no data: grey. */
        MUTED
    }

    private PdfTableLayout(final boolean readableLayout) {
        this(readableLayout, List.of(), Set.of(), Set.of(), false,
                NO_REPEAT_COUNT, Map.of());
    }

    // Missing parts become empty, so the PDF never sees a null.
    private PdfTableLayout(final boolean readableLayout,
                           final List<Float> weights,
                           final Set<Integer> numbers,
                           final Set<Integer> hidden,
                           final boolean hideEmpty,
                           final int repeatColumn,
                           final Map<String, CellTone> cellTones) {
        this.readable = readableLayout;
        this.columnWeights = List.copyOf(Objects.requireNonNullElse(weights, List.of()));
        this.numericColumns = Set.copyOf(Objects.requireNonNullElse(numbers, Set.of()));
        this.hiddenColumns = Set.copyOf(Objects.requireNonNullElse(hidden, Set.of()));
        this.hideEmptyColumns = hideEmpty;
        this.repeatCountColumn = repeatColumn;
        this.tones = Map.copyOf(Objects.requireNonNullElse(cellTones, Map.of()));
    }

    /**
     * The readable layout, with every column visible and the same width.
     *
     * @return a readable layout to refine with the {@code with} methods
     */
    public static PdfTableLayout readableLayout() {
        return new PdfTableLayout(true);
    }

    /**
     * The same layout with relative column widths.
     *
     * @param weights one weight per header, in header order
     * @return a copy with the widths
     */
    public PdfTableLayout withColumnWeights(final List<Float> weights) {
        return new PdfTableLayout(readable, weights, numericColumns, hiddenColumns,
                hideEmptyColumns, repeatCountColumn, tones);
    }

    /**
     * The same layout with the columns that hold numbers.
     *
     * @param columns zero-based columns aligned to the right
     * @return a copy with the numeric columns
     */
    public PdfTableLayout withNumericColumns(final Set<Integer> columns) {
        return new PdfTableLayout(readable, columnWeights, columns, hiddenColumns,
                hideEmptyColumns, repeatCountColumn, tones);
    }

    /**
     * The same layout without some columns.
     *
     * @param columns zero-based columns left out of the PDF
     * @return a copy that hides them
     */
    public PdfTableLayout withHiddenColumns(final Set<Integer> columns) {
        return new PdfTableLayout(readable, columnWeights, numericColumns, columns,
                hideEmptyColumns, repeatCountColumn, tones);
    }

    /**
     * The same layout, leaving out the columns that are empty in every row.
     *
     * @return a copy that hides the empty columns
     */
    public PdfTableLayout withoutEmptyColumns() {
        return new PdfTableLayout(readable, columnWeights, numericColumns,
                hiddenColumns, true, repeatCountColumn, tones);
    }

    /**
     * The same layout, drawing a run of identical rows once.
     *
     * @param column zero-based column that tells how many rows the run had
     * @return a copy that joins the repeated rows
     */
    public PdfTableLayout withRepeatCountColumn(final int column) {
        return new PdfTableLayout(readable, columnWeights, numericColumns,
                hiddenColumns, hideEmptyColumns, column, tones);
    }

    /**
     * The same layout with colored states.
     *
     * @param cellTones exact cell texts and their color, or null for none
     * @return a copy with the colors
     */
    public PdfTableLayout withTones(final Map<String, CellTone> cellTones) {
        return new PdfTableLayout(readable, columnWeights, numericColumns,
                hiddenColumns, hideEmptyColumns, repeatCountColumn, cellTones);
    }
}
