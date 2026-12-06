package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.services.impl.TabularItemFileReader.Sheet;
import org.apache.poi.xssf.model.SharedStrings;
import org.xml.sax.Attributes;
import org.xml.sax.helpers.DefaultHandler;

import java.util.Map;
import java.util.TreeMap;

/**
 * HU108 - Recorre con SAX la hoja de un XLSX, celda por celda y sin guardar el libro en memoria.
 *
 * <p>De cada celda toma el valor guardado segun su tipo (texto, numero, booleano o el resultado de una formula),
 * nunca la formula, y le pasa cada fila a {@link XlsxSheetBuilder}, que arma la planilla.</p>
 */
// El texto de la celda se junta de a pedazos en un StringBuilder que vive lo que dura la lectura de una hoja.
@SuppressWarnings("PMD.AvoidStringBufferField")
final class XlsxSheetHandler extends DefaultHandler {

    /** El elemento de una fila. */
    private static final String ROW = "row";

    /** El elemento de una celda. */
    private static final String CELL = "c";

    /** El elemento del valor guardado de una celda. */
    private static final String VALUE = "v";

    /** El elemento de un texto escrito en la celda. */
    private static final String TEXT = "t";

    /** El elemento de una guia fonetica, cuyo texto no es parte de la celda. */
    private static final String PHONETIC = "rPh";

    /** El atributo con la referencia de la fila o de la celda. */
    private static final String REFERENCE = "r";

    /** El atributo con el tipo de la celda; sin el, es numerica. */
    private static final String TYPE = "t";

    /** El tipo de celda de un texto compartido, el que guarda Excel para casi todo texto. */
    private static final String SHARED_TEXT = "s";

    /** El tipo de celda de un texto escrito dentro de la celda. */
    private static final String INLINE_TEXT = "inlineStr";

    /** El tipo de celda del resultado de texto de una formula. */
    private static final String FORMULA_TEXT = "str";

    /** El tipo de celda de una fecha ISO, que en estas columnas se lee como texto. */
    private static final String DATE = "d";

    /** El tipo de celda de un booleano, guardado como 1 o 0. */
    private static final String BOOLEAN = "b";

    /** Un booleano verdadero, como lo guarda Excel. */
    private static final String TRUE = "1";

    /** El tipo de celda con error. */
    private static final String ERROR = "e";

    /** Los textos compartidos del libro. */
    private final SharedStrings strings;

    /** La planilla que se va armando. */
    private final XlsxSheetBuilder builder;

    /** Las celdas de la fila que se esta leyendo, por posicion. */
    private final Map<Integer, XlsxCell> rowCells = new TreeMap<>();

    /** El valor ({@code <v>}) o el texto en linea ({@code <t>}) de la celda que se esta leyendo. */
    private final StringBuilder text = new StringBuilder();

    /** El numero de la fila que se esta leyendo, como lo ve el profesor. */
    private long rowNumber;

    /** La posicion de la ultima celda leida en la fila, para las celdas sin referencia. */
    private int column = -1;

    /** El tipo de la celda que se esta leyendo, o vacio si es numerica. */
    private String cellType = "";

    /** Si se esta dentro de un elemento cuyo texto es el de la celda. */
    private boolean collecting;

    /** Si se esta dentro de una guia fonetica. */
    private boolean phonetic;

    /**
     * Crea el recorrido de una hoja.
     *
     * @param sharedStrings los textos compartidos del libro
     * @param maxRows       el tope de preguntas por archivo
     */
    XlsxSheetHandler(final SharedStrings sharedStrings, final int maxRows) {
        super();
        this.strings = sharedStrings;
        this.builder = new XlsxSheetBuilder(maxRows);
    }

    @Override
    public void startElement(final String uri, final String localName, final String qName, final Attributes attributes) {
        switch (localName) {
            case ROW -> startRow(attributes.getValue(REFERENCE));
            case CELL -> startCell(attributes.getValue(REFERENCE), attributes.getValue(TYPE));
            case VALUE -> collect(true);
            case TEXT -> collect(!phonetic);
            case PHONETIC -> setPhonetic(true);
            default -> {
                // El resto (formulas, estilos, columnas) no cambia el valor de la celda.
            }
        }
    }

    @Override
    public void endElement(final String uri, final String localName, final String qName) {
        switch (localName) {
            case VALUE, TEXT -> collect(false);
            case PHONETIC -> setPhonetic(false);
            case CELL -> endCell();
            case ROW -> builder.add(rowNumber, rowCells);
            default -> {
                // Nada que cerrar.
            }
        }
    }

    @Override
    public void characters(final char[] chars, final int start, final int length) {
        if (collecting) {
            text.append(chars, start, length);
        }
    }

    /**
     * La planilla leida; ver {@link XlsxSheetBuilder#sheet()}.
     *
     * @return el encabezado y las filas con datos
     */
    Sheet sheet() {
        return builder.sheet();
    }

    private void collect(final boolean inside) {
        collecting = inside;
    }

    private void setPhonetic(final boolean inside) {
        phonetic = inside;
    }

    private void startRow(final String reference) {
        rowNumber = reference == null ? rowNumber + 1 : Long.parseLong(reference);
        column = -1;
        rowCells.clear();
    }

    private void startCell(final String reference, final String type) {
        column = reference == null ? column + 1 : XlsxCell.columnOf(reference);
        cellType = type == null ? "" : type;
        text.setLength(0);
    }

    private void endCell() {
        final String raw = text.toString();
        final XlsxCell cell = switch (cellType) {
            case SHARED_TEXT -> XlsxCell.ofText(sharedText(raw));
            case INLINE_TEXT, FORMULA_TEXT, DATE -> XlsxCell.ofText(raw);
            case BOOLEAN -> XlsxCell.ofText(raw.isEmpty() ? "" : String.valueOf(TRUE.equals(raw)));
            case ERROR -> XlsxCell.ofError();
            default -> XlsxCell.ofNumber(raw);
        };
        if (!cell.isBlank()) {
            rowCells.put(column, cell);
        }
    }

    private String sharedText(final String index) {
        final int position = Integer.parseInt(index.trim());
        if (position < 0 || position >= strings.getCount()) {
            // El indice apunta fuera de la tabla: el libro esta roto.
            throw new IllegalArgumentException("texto compartido inexistente: " + position);
        }
        return strings.getItemAt(position).getString();
    }
}
