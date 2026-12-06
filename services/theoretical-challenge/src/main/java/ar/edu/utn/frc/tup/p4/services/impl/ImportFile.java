package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.exceptions.FieldRuleViolationException;
import ar.edu.utn.frc.tup.p4.services.ItemFileImportService;
import ar.edu.utn.frc.tup.p4.services.ItemFileReader;
import ar.edu.utn.frc.tup.p4.services.ItemFileReader.FileEntry;
import org.springframework.http.HttpStatus;

import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

/**
 * HU93 - Lo que impide leer un archivo de importacion entero, antes de mirar sus preguntas: el lector de su
 * extension, los topes de bytes y de preguntas, y las filas que eligio el profesor en la previsualizacion.
 *
 * <p>Lo comparten la importacion y la previsualizacion, asi que las dos rechazan el mismo archivo con el mismo
 * motivo.</p>
 */
final class ImportFile {

    /** Se mando la seleccion sin ninguna fila. */
    static final String ROWS_EMPTY = "item_import.rows.empty";

    /** Una fila elegida que no esta en el archivo. */
    static final String ROWS_UNKNOWN = "item_import.rows.unknown";

    /** Los lectores por extension, ordenados para que el mensaje de formatos admitidos sea estable. */
    private final Map<String, ItemFileReader> readers;

    /** Cuantas preguntas admite un archivo. */
    private final int maxQuestions;

    /** Cuantos bytes admite un archivo. */
    private final long maxBytes;

    /**
     * Arma la lectura con los lectores que haya.
     *
     * @param fileReaders un lector por formato
     * @param maxRows     el tope de preguntas por archivo
     * @param sizeLimit   el tope de bytes por archivo
     * @throws IllegalStateException si dos lectores reclaman la misma extension
     */
    ImportFile(final List<ItemFileReader> fileReaders, final int maxRows, final long sizeLimit) {
        this.readers = byExtension(fileReaders);
        this.maxQuestions = maxRows;
        this.maxBytes = sizeLimit;
    }

    /**
     * El lector del formato, despues de rechazar lo que impide leer el archivo antes de abrirlo.
     *
     * @param fileName el nombre del archivo
     * @param content  el contenido
     * @return el lector de su extension
     */
    ItemFileReader readerFor(final String fileName, final byte[] content) {
        if (content.length == 0) {
            throw FileRejections.of(FileRejections.EMPTY, "");
        }
        final ItemFileReader reader = readers.get(extensionOf(fileName));
        if (reader == null) {
            throw FileRejections.of(FileRejections.FORMAT_UNSUPPORTED,
                    "; allowed: " + String.join(", ", readers.keySet()), Map.of("allowed", String.join(", ", readers.keySet())));
        }
        if (content.length > maxBytes) {
            throw FileRejections.of(FileRejections.TOO_LARGE, "; max_bytes: " + maxBytes, Map.of("maxBytes", maxBytes));
        }
        return reader;
    }

    /**
     * Las preguntas del archivo, si no pasan el tope.
     *
     * @param reader  el lector de su extension
     * @param content el contenido
     * @return las preguntas, en el orden del archivo
     */
    List<FileEntry> read(final ItemFileReader reader, final byte[] content) {
        final List<FileEntry> entries = reader.read(content);
        if (entries.size() > maxQuestions) {
            throw FileRejections.of(FileRejections.TOO_MANY_ROWS, "; max: " + maxQuestions, Map.of("max", maxQuestions));
        }
        return entries;
    }

    /**
     * Las preguntas que eligio el profesor, en el orden del archivo.
     *
     * @param entries las preguntas del archivo
     * @param rows    las filas elegidas, o {@code null} para todas
     * @return las elegidas
     * @throws FieldRuleViolationException 400 si no se eligio ninguna o alguna no esta en el archivo: es otro
     *                                     archivo que el de la previsualizacion, o una fila mal mandada
     */
    static List<FileEntry> selected(final List<FileEntry> entries, final Set<Long> rows) {
        if (rows == null) {
            return entries;
        }
        if (rows.isEmpty()) {
            throw new FieldRuleViolationException(HttpStatus.BAD_REQUEST, ItemFileImportService.ROWS_FIELD, ROWS_EMPTY,
                    Map.of(), ItemFileImportService.ROWS_FIELD + ": " + ROWS_EMPTY, null);
        }
        final Set<Long> present = new HashSet<>();
        entries.forEach(entry -> present.add(entry.rowNumber()));
        final String unknown = rows.stream().filter(row -> !present.contains(row)).sorted()
                .map(String::valueOf).collect(Collectors.joining(", "));
        if (!unknown.isEmpty()) {
            throw new FieldRuleViolationException(HttpStatus.BAD_REQUEST, ItemFileImportService.ROWS_FIELD, ROWS_UNKNOWN,
                    Map.of(ItemFileImportService.ROWS_FIELD, unknown),
                    ItemFileImportService.ROWS_FIELD + ": " + ROWS_UNKNOWN + "; rows: " + unknown, null);
        }
        return entries.stream().filter(entry -> rows.contains(entry.rowNumber())).toList();
    }

    /**
     * Las extensiones que lee el lector de un formato: GIFT se importa tambien como {@code .txt}, que es como lo
     * exporta Moodle.
     *
     * @param format el nombre del formato, que es tambien su extension principal
     * @return las extensiones en orden alfabetico, o vacio si ningun lector lee ese formato
     */
    List<String> extensionsOf(final String format) {
        final ItemFileReader reader = readers.get(format);
        return readers.entrySet().stream()
                .filter(entry -> reader != null && reader.equals(entry.getValue()))
                .map(Map.Entry::getKey)
                .toList();
    }

    /**
     * La extension de un archivo, en minuscula: Windows guarda tanto {@code .csv} como {@code .CSV}.
     *
     * @param fileName el nombre del archivo, o {@code null}
     * @return la extension sin punto, o vacio si no tiene
     */
    static String extensionOf(final String fileName) {
        if (fileName == null || fileName.lastIndexOf('.') < 0) {
            return "";
        }
        return fileName.substring(fileName.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
    }

    private static Map<String, ItemFileReader> byExtension(final List<ItemFileReader> fileReaders) {
        final Map<String, ItemFileReader> byExtension = new TreeMap<>();
        for (final ItemFileReader reader : fileReaders) {
            for (final String extension : reader.extensions()) {
                final ItemFileReader previous = byExtension.put(extension.toLowerCase(Locale.ROOT), reader);
                if (previous != null) {
                    // Que gane uno de los dos dependeria del orden de los beans: mejor no arrancar.
                    throw new IllegalStateException("dos lectores de importacion para la extension '" + extension
                            + "': " + previous.getClass().getSimpleName() + " y " + reader.getClass().getSimpleName());
                }
            }
        }
        return Collections.unmodifiableMap(byExtension);
    }
}
