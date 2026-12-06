package com.utn.tpi.roadmap.events;

import com.fasterxml.jackson.core.JsonProcessingException;
import lombok.Getter;

/**
 * Excepción lanzada cuando un campo de timestamp no cumple con el formato
 * estricto ISO-8601 con offset (Z o ±hh:mm).
 */
@Getter
public class InvalidTimestampException extends JsonProcessingException {

    /** Identificador de serialización. */
    private static final long serialVersionUID = 1L;

    /** Nombre del campo con timestamp inválido. */
    private final String field;

    /** Valor no parseable recibido. */
    private final String value;

    /**
     * Construye la excepción con campo y valor.
     * @param targetField nombre del campo
     * @param rawValue valor recibido
     */
    public InvalidTimestampException(String targetField, String rawValue) {
        this(targetField, rawValue, null);
    }

    /**
     * Construye la excepción con campo, valor y causa.
     * @param targetField nombre del campo
     * @param rawValue valor recibido
     * @param cause causa original del error de parseo
     */
    public InvalidTimestampException(String targetField, String rawValue, Throwable cause) {
        super("Invalid timestamp for field " + targetField + ": " + rawValue, cause);
        this.field = targetField;
        this.value = rawValue;
    }
}
