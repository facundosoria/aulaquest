package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.services.impl.ItemRowMapper.NumberNotation;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;
import org.apache.commons.csv.DuplicateHeaderMode;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * HU93 (spike) - Lee un CSV de preguntas, como lo exporta Excel en ingles o en espanol.
 *
 * <p>Acepta UTF-8 con o sin BOM (y nada mas: ver {@link Utf8Text}) y separador {@code ,} o {@code ;}, que se
 * detecta en el encabezado. El separador
 * tambien dice como estan escritos los numeros: Excel y LibreOffice sacan los dos de la misma configuracion
 * regional, y usan {@code ;} justamente donde la coma es el decimal. Asi, en un archivo con {@code ;} el numero
 * {@code 1.000} es mil y {@code 3,142} es 3,142; en uno con {@code ,}, {@code 1,000} es mil y {@code 3.142}
 * es 3,142.</p>
 */
@SuppressWarnings("PMD.AtLeastOneConstructor")
@Component
public class CsvItemFileReader extends TabularItemFileReader {

    /** La extension del formato. */
    static final String EXTENSION = "csv";

    /** El separador habitual. */
    private static final char COMMA = ',';

    /** El separador de Excel en espanol, que usa la coma para los decimales. */
    private static final char SEMICOLON = ';';

    /** El numero de fila del encabezado: las filas de datos empiezan en 2, como en la planilla. */
    private static final int HEADER_ROW = 1;

    /**
     * Lee archivos {@code .csv}.
     *
     * @return {@code csv}
     */
    @Override
    public Set<String> extensions() {
        return Set.of(EXTENSION);
    }

    /**
     * Lee el CSV con Commons CSV.
     *
     * <p>El numero de fila es el del registro, no el de la linea del archivo: una celda con un salto de linea
     * entre comillas sigue siendo una sola fila en Excel, y el profesor la busca por ese numero.</p>
     *
     * @param content el contenido del archivo
     * @return la planilla
     */
    @Override
    protected Sheet sheetOf(final byte[] content) {
        final String text = Utf8Text.decode(content);
        if (text.isBlank()) {
            throw FileRejections.of(FileRejections.EMPTY, "");
        }
        final char delimiter = delimiterOf(text);
        final CSVFormat format = CSVFormat.DEFAULT.builder()
                .setDelimiter(delimiter)
                .setHeader()
                .setSkipHeaderRecord(true)
                // Una columna repetida pisaria a la otra sin avisar: se rechaza el archivo.
                .setDuplicateHeaderMode(DuplicateHeaderMode.DISALLOW)
                // Las filas vacias se leen y se descartan despues, para que el numero de fila siga siendo el de la planilla.
                .setIgnoreEmptyLines(false)
                .setTrim(true)
                .get();
        final CSVParser parser;
        try {
            parser = format.parse(new StringReader(text));
        } catch (IOException | UncheckedIOException | IllegalArgumentException | IllegalStateException malformed) {
            // Commons CSV lee el encabezado al abrir: asi avisa un encabezado repetido (IllegalArgumentException).
            // El texto ya esta en memoria: no hay otra E/S que falle.
            throw FileRejections.of(FileRejections.MALFORMED, malformed);
        }
        try (parser) {
            final List<SheetRow> rows = new ArrayList<>();
            for (final CSVRecord record : parser) {
                rows.add(new SheetRow(record.getRecordNumber() + HEADER_ROW, cellsOf(record)));
            }
            return new Sheet(parser.getHeaderNames(), rows, notationOf(delimiter));
        } catch (IOException | UncheckedIOException | IllegalArgumentException | IllegalStateException malformed) {
            // Una comilla sin cerrar (UncheckedIOException) corta la lectura en la fila que sigue a la ultima leida:
            // se la nombra para que el profesor sepa donde corregir el archivo.
            final long row = parser.getRecordNumber() + 1 + HEADER_ROW;
            throw FileRejections.of(FileRejections.MALFORMED, "; row: " + row, Map.of("row", row), malformed);
        }
    }

    private static Map<String, String> cellsOf(final CSVRecord record) {
        final Map<String, String> cells = new LinkedHashMap<>();
        // BAN-02: se quita el apostrofo con el que la exportacion protege un texto que parece formula.
        record.getParser().getHeaderNames().forEach(column ->
                cells.put(column, record.isSet(column) ? CsvFormulaGuard.unguard(record.get(column)) : ""));
        return cells;
    }

    /**
     * El separador del archivo, mirando el encabezado: Excel en espanol usa {@code ;}.
     *
     * @param text el contenido del archivo
     * @return {@code ;} si el encabezado tiene mas puntos y coma que comas, {@code ,} si no
     */
    private static char delimiterOf(final String text) {
        final int end = text.indexOf('\n');
        final String header = end < 0 ? text : text.substring(0, end);
        final long semicolons = header.chars().filter(character -> character == SEMICOLON).count();
        final long commas = header.chars().filter(character -> character == COMMA).count();
        return semicolons > commas ? SEMICOLON : COMMA;
    }

    /**
     * Como estan escritos los numeros, segun el separador del archivo.
     *
     * @param delimiter el separador detectado
     * @return coma decimal y punto de miles con {@code ;}; punto decimal y coma de miles con {@code ,}
     */
    private static NumberNotation notationOf(final char delimiter) {
        return delimiter == SEMICOLON ? NumberNotation.DECIMAL_COMMA : NumberNotation.DECIMAL_POINT;
    }
}
