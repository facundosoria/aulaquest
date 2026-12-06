package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.services.impl.ItemRowMapper.NumberNotation;
import ar.edu.utn.frc.tup.p4.services.impl.TabularItemFileReader.Sheet;
import ar.edu.utn.frc.tup.p4.services.impl.TabularItemFileReader.SheetRow;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * HU108 - Arma la planilla de un XLSX con las filas que va leyendo {@link XlsxSheetHandler}.
 *
 * <p>La primera fila con datos es el encabezado; las demas son preguntas, con el numero de fila de Excel. Una celda
 * con error ({@code #N/A}, {@code #DIV/0!}) no se importa como texto: rechaza su fila ({@link #CELL_ERROR}).</p>
 *
 * <p>Una columna sin nombre en el encabezado se ignora mientras ninguna fila tenga datos en ella. Si los tiene, el
 * archivo se rechaza como una columna desconocida, nombrada por su letra: ese dato no iria a ningun lado.</p>
 */
final class XlsxSheetBuilder {

    /** Una celda con error de Excel ({@code #N/A}, {@code #REF!}...). */
    static final String CELL_ERROR = "item_import.cell.error";

    /**
     * Un numero escrito como texto que se lee distinto en espanol y en ingles ({@code 1.000} es mil o uno): una
     * celda de texto no dice su convencion, y adivinar corregiria mal a todos los alumnos.
     */
    static final String NUMBER_AMBIGUOUS = "item_import.number.ambiguous";

    /** Las columnas con un numero decimal, que se leen con su convencion. */
    private static final Set<String> NUMBER_COLUMNS = Set.of(ItemRowMapper.NUMERIC_ANSWER, ItemRowMapper.TOLERANCE);

    /** El tope de preguntas: la lectura corta al pasarlo. */
    private final int maxQuestions;

    /** El nombre de cada columna del encabezado, por su posicion; vacio hasta leer el encabezado. */
    private final Map<Integer, String> header = new TreeMap<>();

    /** Las filas con datos ya leidas. */
    private final List<SheetRow> rows = new ArrayList<>();

    /** Las columnas sin nombre que tienen datos, por su posicion. */
    private final Set<Integer> unnamedWithData = new TreeSet<>();

    /** Si el encabezado ya se leyo. */
    private boolean headerRead;

    /**
     * Crea la planilla vacia.
     *
     * @param maxRows el tope de preguntas por archivo
     */
    XlsxSheetBuilder(final int maxRows) {
        this.maxQuestions = maxRows;
    }

    /**
     * Suma una fila leida: el encabezado si es la primera con datos, una pregunta si no.
     *
     * @param rowNumber el numero de fila de Excel
     * @param cells     las celdas con algo, por posicion de columna
     * @throws org.springframework.web.server.ResponseStatusException 400 si el encabezado repite una columna, o si
     *                                                                 la fila pasa el tope de preguntas
     */
    void add(final long rowNumber, final Map<Integer, XlsxCell> cells) {
        if (cells.isEmpty()) {
            return;
        }
        if (headerRead) {
            addQuestion(rowNumber, cells);
        } else {
            readHeader(cells);
        }
    }

    /**
     * La planilla leida.
     *
     * @return el encabezado y las filas con datos, con los numeros en {@link NumberNotation#DECIMAL_POINT}
     * @throws org.springframework.web.server.ResponseStatusException 400 si la hoja no tiene nada, o si una columna
     *                                                                 sin nombre tiene datos
     */
    Sheet sheet() {
        if (!headerRead) {
            throw FileRejections.of(FileRejections.EMPTY, "");
        }
        if (!unnamedWithData.isEmpty()) {
            final String columns = String.join(", ", unnamedWithData.stream().map(XlsxCell::letterOf).toList());
            throw FileRejections.of(TabularItemFileReader.HEADER_UNKNOWN, "; columns: "
                    + columns, Map.of("columns", columns));
        }
        return new Sheet(List.copyOf(header.values()), List.copyOf(rows), NumberNotation.DECIMAL_POINT);
    }

    private void readHeader(final Map<Integer, XlsxCell> cells) {
        cells.forEach((position, cell) -> header.put(position, cell.value().trim()));
        header.values().removeIf(String::isEmpty);
        if (Set.copyOf(header.values()).size() < header.size()) {
            // Igual que en el CSV: una columna repetida pisaria a la otra sin avisar.
            throw FileRejections.of(FileRejections.MALFORMED, "");
        }
        headerRead = true;
    }

    private void addQuestion(final long rowNumber, final Map<Integer, XlsxCell> row) {
        final Map<String, String> cells = new LinkedHashMap<>();
        header.values().forEach(name -> cells.put(name, ""));
        final Map<String, String> unreadable = new TreeMap<>();
        row.forEach((position, cell) -> {
            final String name = header.get(position);
            if (name == null) {
                unnamedWithData.add(position);
            } else if (cell.error()) {
                unreadable.put(name, CELL_ERROR);
            } else {
                readInto(name, cell, cells, unreadable);
            }
        });
        if (rows.size() == maxQuestions) {
            // Esta fila ya es una de mas: no se recorre el resto de la hoja.
            throw FileRejections.of(FileRejections.TOO_MANY_ROWS, "; max: " + maxQuestions, Map.of("max", maxQuestions));
        }
        rows.add(new SheetRow(rowNumber, cells, unreadable));
    }

    private static void readInto(final String name, final XlsxCell cell, final Map<String, String> cells,
                                 final Map<String, String> unreadable) {
        if (cell.number() || !NUMBER_COLUMNS.contains(name)) {
            cells.put(name, cell.value());
            return;
        }
        final Optional<String> number = XlsxCell.numberOfText(cell.value().trim());
        if (number.isPresent()) {
            cells.put(name, number.get());
        } else {
            unreadable.put(name, NUMBER_AMBIGUOUS);
        }
    }
}
