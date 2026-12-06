package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.services.ItemFileImportService;
import ar.edu.utn.frc.tup.p4.exceptions.FieldRuleViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;

/**
 * HU93 (spike) - Los rechazos del archivo entero, con la forma {@code file: regla; detalle} que usa todo el
 * servicio. Los arman el servicio y cada lector, asi que el formato del mensaje vive en un solo lugar.
 */
final class FileRejections {

    /** Vacio, sin ningun byte o solo con espacios. */
    static final String EMPTY = "item_import.file.empty";

    /** Una extension que ningun lector admite. */
    static final String FORMAT_UNSUPPORTED = "item_import.format.unsupported";

    /** Mas bytes que {@code app.import.max-bytes}. */
    static final String TOO_LARGE = "item_import.file.too_large";

    /** Mas preguntas que {@code app.import.max-questions}. */
    static final String TOO_MANY_ROWS = "item_import.too_many_rows";

    /** Un archivo que el lector no puede recorrer (comillas sin cerrar, encabezado repetido...). */
    static final String MALFORMED = "item_import.file.malformed";

    /** Un archivo de texto que no esta en UTF-8 (el "CSV (delimitado por comas)" de Excel en Windows). */
    static final String ENCODING = "item_import.file.encoding";

    private FileRejections() {
    }

    /**
     * Un rechazo del archivo entero.
     *
     * @param rule   el codigo punteado de la regla
     * @param detail lo que sigue a la regla ({@code ; max: 200}), o vacio
     * @return el 400 con el campo {@code file}
     */
    static ResponseStatusException of(final String rule, final String detail) {
        return of(rule, detail, Map.of());
    }

    /**
     * Conserva el mensaje anterior y entrega sus parametros como datos, sin extraerlos de la cadena.
     *
     * @param rule   la regla del archivo
     * @param detail el detalle de compatibilidad
     * @param params los datos con los nombres del contrato comun, en camelCase
     * @return el rechazo estructurado, con el mismo status y mensaje
     */
    static ResponseStatusException of(final String rule, final String detail, final Map<String, Object> params) {
        return new FieldRuleViolationException(HttpStatus.BAD_REQUEST, ItemFileImportService.FILE_FIELD, rule,
                params, message(rule, detail), null);
    }

    /**
     * Un rechazo del archivo entero que conserva la excepcion que lo provoco.
     *
     * @param rule  el codigo punteado de la regla
     * @param cause lo que fallo al leer
     * @return el 400 con el campo {@code file}
     */
    static ResponseStatusException of(final String rule, final Throwable cause) {
        return new FieldRuleViolationException(HttpStatus.BAD_REQUEST, ItemFileImportService.FILE_FIELD, rule,
                Map.of(), message(rule, ""), cause);
    }

    /**
     * Un rechazo del archivo entero con sus parametros y la excepcion que lo provoco.
     *
     * @param rule   el codigo punteado de la regla
     * @param detail lo que sigue a la regla ({@code ; row: 3}), o vacio
     * @param params los datos con los nombres del contrato comun, en camelCase
     * @param cause  lo que fallo al leer
     * @return el 400 con el campo {@code file}
     */
    static ResponseStatusException of(final String rule, final String detail, final Map<String, Object> params,
                                      final Throwable cause) {
        return new FieldRuleViolationException(HttpStatus.BAD_REQUEST, ItemFileImportService.FILE_FIELD, rule,
                params, message(rule, detail), cause);
    }

    private static String message(final String rule, final String detail) {
        return ItemFileImportService.FILE_FIELD + ": " + rule + detail;
    }
}
