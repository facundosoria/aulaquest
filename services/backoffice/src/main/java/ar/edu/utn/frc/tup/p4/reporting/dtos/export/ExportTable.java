package ar.edu.utn.frc.tup.p4.reporting.dtos.export;

import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Headers and rows of an export, with the columns that hold numbers.
 * Not a wire DTO: it never travels over HTTP nor Kafka.
 * @param headers column headers
 * @param rows row cells, already formatted as text
 * @param numericColumns zero-based columns a spreadsheet may store as numbers
 * @param meta title, logo and facts of the report, or null (PDF only)
 */
public record ExportTable(List<String> headers, List<List<String>> rows, Set<Integer> numericColumns,
                          ExportReportMeta meta) {

    /** Missing parts become empty, so a writer never sees a null. */
    public ExportTable {
        headers = Objects.requireNonNullElse(headers, List.of());
        rows = Objects.requireNonNullElse(rows, List.of());
        numericColumns = Set.copyOf(Objects.requireNonNullElse(numericColumns, Set.of()));
    }

    /**
     * A table without report information.
     *
     * @param tableHeaders column headers
     * @param tableRows row cells, already formatted as text
     * @param tableNumericColumns columns a spreadsheet may store as numbers
     */
    public ExportTable(final List<String> tableHeaders, final List<List<String>> tableRows,
                       final Set<Integer> tableNumericColumns) {
        this(tableHeaders, tableRows, tableNumericColumns, null);
    }

    /**
     * The same table with the information of its report.
     *
     * @param reportMeta title, logo and facts of the report
     * @return a copy that carries them
     */
    public ExportTable withMeta(final ExportReportMeta reportMeta) {
        return new ExportTable(headers, rows, numericColumns, reportMeta);
    }

    /**
     * A table whose cells are all text.
     *
     * @param headers column headers
     * @param rows row cells
     * @return the table, with no numeric column
     */
    public static ExportTable of(final List<String> headers, final List<List<String>> rows) {
        return new ExportTable(headers, rows, Set.of());
    }
}
