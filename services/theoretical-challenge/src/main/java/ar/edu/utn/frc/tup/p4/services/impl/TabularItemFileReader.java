package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.services.ItemFileImportService.RowProblem;
import ar.edu.utn.frc.tup.p4.services.ItemFileReader;
import ar.edu.utn.frc.tup.p4.services.impl.ItemRowMapper.NumberNotation;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * HU93 (spike) - Lo comun a los formatos de planilla: una pregunta por fila y una columna por dato (patron
 * Template Method).
 *
 * <p>{@link #read} fija los pasos: validar el encabezado, descartar las filas vacias y armar cada fila con
 * {@link ItemRowMapper}. Cada formato implementa solo {@link #sheetOf}, que saca las celdas de su archivo.
 * CSV es el primero; XLSX u ODS reusan el resto tal cual, con las mismas columnas y los mismos errores.</p>
 */
@SuppressWarnings("PMD.AtLeastOneConstructor")
abstract class TabularItemFileReader implements ItemFileReader {

    /** Las columnas sin las que una fila no es una pregunta. */
    static final Set<String> REQUIRED_COLUMNS = Set.of(ItemRowMapper.TYPE, ItemRowMapper.STATEMENT);

    /** Falta una columna obligatoria. */
    static final String HEADER_MISSING = "item_import.header.missing";

    /** Una columna que no existe. */
    static final String HEADER_UNKNOWN = "item_import.header.unknown";

    /**
     * Lee la planilla y arma una entrada por fila con datos.
     *
     * @param content el contenido del archivo
     * @return una entrada por fila no vacia, con el numero de fila de la planilla
     */
    @Override
    public final List<FileEntry> read(final byte[] content) {
        final Sheet sheet = sheetOf(content);
        requireKnownColumns(sheet.header());
        // Las filas vacias se descartan antes de contar: Excel suele dejar al final filas ";;;;" y no son
        // preguntas, asi que no pueden hacer que un archivo chico pase el tope.
        return sheet.rows().stream()
                .filter(row -> !row.isBlank())
                .map(row -> entryOf(row, sheet.numbers()))
                .toList();
    }

    /**
     * HU108 - Una fila con una celda que el formato no pudo leer se rechaza con esa celda, sin armarla: armarla
     * sin el dato importaria otra pregunta que la de la planilla.
     *
     * @param row     la fila
     * @param numbers como estan escritos los numeros en este formato
     * @return la entrada con el pedido, o con los problemas de sus celdas
     */
    private static FileEntry entryOf(final SheetRow row, final NumberNotation numbers) {
        if (row.unreadable().isEmpty()) {
            return ItemRowMapper.map(row.rowNumber(), row.cells(), numbers);
        }
        return FileEntry.rejected(row.rowNumber(), row.unreadable().entrySet().stream()
                .map(cell -> new RowProblem(row.rowNumber(), cell.getKey(), cell.getValue()))
                .sorted(Comparator.comparing(RowProblem::field))
                .toList());
    }

    /**
     * Los errores de un campo del alta se informan con la columna de la planilla.
     *
     * @param requestField el campo como lo nombra el validador del alta
     * @return la columna de la planilla, o el mismo campo si no sale de ninguna
     */
    @Override
    public String fieldName(final String requestField) {
        return ItemRowMapper.columnOf(requestField);
    }

    /**
     * Saca el encabezado y las celdas del archivo, lo unico que cambia entre formatos de planilla.
     *
     * @param content el contenido del archivo
     * @return la planilla, con las filas vacias incluidas para no correr la numeracion
     * @throws org.springframework.web.server.ResponseStatusException 400 si el archivo no se puede leer
     */
    protected abstract Sheet sheetOf(byte[] content);

    private static void requireKnownColumns(final List<String> header) {
        final List<String> missing = REQUIRED_COLUMNS.stream()
                .filter(column -> !header.contains(column))
                .sorted()
                .toList();
        if (!missing.isEmpty()) {
            throw FileRejections.of(HEADER_MISSING, "; columns: " + String.join(", ", missing),
                    Map.of("columns", String.join(", ", missing)));
        }
        // Una columna que no existe se rechaza: con un nombre mal escrito, ese dato se perderia en silencio.
        final List<String> unknown = header.stream()
                .filter(column -> !ItemRowMapper.COLUMNS.contains(column))
                .sorted()
                .toList();
        if (!unknown.isEmpty()) {
            throw FileRejections.of(HEADER_UNKNOWN, "; columns: " + String.join(", ", unknown),
                    Map.of("columns", String.join(", ", unknown)));
        }
    }

    /**
     * Una planilla leida.
     *
     * @param header  los nombres de las columnas, como estan en la primera fila
     * @param rows    las filas de datos, incluidas las vacias
     * @param numbers como estan escritos los numeros en este formato
     */
    record Sheet(List<String> header, List<SheetRow> rows, NumberNotation numbers) {
    }

    /**
     * Una fila de la planilla.
     *
     * @param rowNumber  el numero de fila que ve el profesor, contando el encabezado como 1
     * @param cells      las celdas por nombre de columna
     * @param unreadable HU108: las celdas que el formato no pudo leer, por columna, con la regla de cada una
     */
    record SheetRow(long rowNumber, Map<String, String> cells, Map<String, String> unreadable) {

        /**
         * Una fila en la que se leyeron todas las celdas, como las de un CSV.
         *
         * @param number el numero de fila que ve el profesor
         * @param values las celdas por nombre de columna
         */
        SheetRow(final long number, final Map<String, String> values) {
            this(number, values, Map.of());
        }

        boolean isBlank() {
            return unreadable.isEmpty() && cells.values().stream().allMatch(String::isBlank);
        }
    }
}
