package com.utn.tpi.roadmap.models;

import com.fasterxml.jackson.annotation.JsonValue;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Momento de la ventana de un desafío respecto de la consulta. Los próximos
 * desafíos del Home solo usan {@code upcoming} y {@code open}; el calendario
 * del alumno suma {@code closed} y {@code completed}.
 */
@Schema(description = "Estado de la ventana del desafío")
public enum WindowStatus {

    /** Abre más adelante. */
    UPCOMING("upcoming"),

    /** Ya abrió y todavía no cerró. */
    OPEN("open"),

    /** Ya cerró. */
    CLOSED("closed"),

    /** El alumno ya lo completó, sin importar la ventana. */
    COMPLETED("completed");

    /** Valor estable publicado en el contrato JSON. */
    private final String wireValue;

    WindowStatus(String serializedValue) {
        wireValue = serializedValue;
    }

    /**
     * Valor del estado.
     * @return nombre en inglés, en minúsculas
     */
    @JsonValue
    public String value() {
        return wireValue;
    }
}
