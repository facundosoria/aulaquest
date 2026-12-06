package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.models.TelemetryEventType;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;

/**
 * HU113: claves y reglas del objeto {@code data} de cada tipo de evento de telemetría.
 *
 * <p>Separada de {@link TelemetryPayloadValidator}, que valida el lote: aquí vive el catálogo cerrado de
 * eventos, una regla por tipo, y el evaluador de alertas lee los datos con las mismas claves.</p>
 */
public final class TelemetryEventData {
    /** Clave que informa caracteres pegados o copiados. */
    public static final String LENGTH = "length";
    /** Clave que distingue el pegado interno. */
    public static final String INTERNAL = "internal";
    /** Clave que identifica una copia desde el enunciado. */
    public static final String FROM_STATEMENT = "from_statement";
    /** Clave con los caracteres insertados. */
    public static final String INSERTED = "inserted";
    /** Clave con los caracteres borrados. */
    public static final String DELETED = "deleted";
    /** Clave con las teclas registradas. */
    public static final String KEYSTROKES = "keystrokes";
    /** Clave con la duración de la ventana de entrada. */
    public static final String WINDOW_MS = "window_ms";
    /** Clave con el texto de una captura de respuesta. */
    public static final String TEXT = "text";

    /** Máximo de caracteres de una captura de respuesta. */
    private static final int MAX_SNAPSHOT_CHARS = 10_000;
    /** Máxima ventana admitida para diferencias de entrada. */
    private static final int MAX_INPUT_WINDOW_MS = 2_000;

    private TelemetryEventData() {
    }

    /**
     * Valida que {@code data} tenga exactamente las claves y los valores que admite el tipo.
     * @param type tipo del evento
     * @param data objeto libre recibido
     */
    public static void validate(final TelemetryEventType type, final JsonNode data) {
        if (data == null || !data.isObject()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "data: debe ser un objeto");
        }
        switch (type) {
            case VISIBILITY_HIDDEN, VISIBILITY_VISIBLE, WINDOW_BLUR, WINDOW_FOCUS -> requireKeys(data);
            case PASTE -> validatePaste(data);
            case COPY -> validateCopy(data);
            case INPUT_DELTA -> validateInputDelta(data);
            case ANSWER_SNAPSHOT -> validateSnapshot(data);
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "type: tipo de evento inválido");
        }
    }

    private static void validatePaste(final JsonNode data) {
        requireKeys(data, LENGTH, INTERNAL);
        if (!nonNegativeInteger(data, LENGTH) || !data.path(INTERNAL).isBoolean()) {
            invalidData("data.length o data.internal");
        }
    }

    private static void validateCopy(final JsonNode data) {
        requireKeys(data, LENGTH, FROM_STATEMENT);
        if (!nonNegativeInteger(data, LENGTH) || !data.path(FROM_STATEMENT).isBoolean()) {
            invalidData("data.length o data.from_statement");
        }
    }

    private static void validateInputDelta(final JsonNode data) {
        requireKeys(data, INSERTED, DELETED, KEYSTROKES, WINDOW_MS);
        final JsonNode window = data.path(WINDOW_MS);
        if (!nonNegativeInteger(data, INSERTED) || !nonNegativeInteger(data, DELETED)
                || !nonNegativeInteger(data, KEYSTROKES) || !window.isIntegralNumber()
                || !window.canConvertToInt() || window.asInt() < 1 || window.asInt() > MAX_INPUT_WINDOW_MS) {
            invalidData("data.inserted, data.deleted, data.keystrokes o data.window_ms");
        }
    }

    private static void validateSnapshot(final JsonNode data) {
        requireKeys(data, TEXT);
        if (!data.path(TEXT).isTextual() || data.path(TEXT).asString().length() > MAX_SNAPSHOT_CHARS) {
            invalidData("data.text");
        }
    }

    private static boolean nonNegativeInteger(final JsonNode data, final String key) {
        return data.path(key).isIntegralNumber() && data.path(key).canConvertToInt()
                && data.path(key).asLong() >= 0;
    }

    private static void requireKeys(final JsonNode data, final String... expected) {
        if (data.size() != expected.length) {
            invalidData("data: contiene campos faltantes o desconocidos");
        }
        for (final String key : expected) {
            if (!data.has(key)) {
                invalidData("data." + key);
            }
        }
    }

    private static void invalidData(final String field) {
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, field + ": valor inválido");
    }
}
