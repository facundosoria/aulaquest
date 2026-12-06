package com.utn.tpi.roadmap.models;

import com.fasterxml.jackson.annotation.JsonValue;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Estado de un nodo para un alumno en el progreso general. Es el resumen del
 * motivo de bloqueo (HU-14): {@code locked} si hay motivo, {@code enabled}
 * si no. Fallar un intento no es una transición de estado, es un evento
 * aparte (RF-DES-07); el motivo {@code no_lives} depende solo de las vidas.
 */
@Schema(description = "Estado del nodo para el alumno")
public enum NodeStatus {

    /** Todavía no se puede intentar: ver {@code blockReason}. */
    LOCKED("locked"),

    /** Se puede intentar: ningún motivo lo bloquea. */
    ENABLED("enabled"),

    /** Ya lo superó, o ya lo leyó si es CONTENIDO. */
    COMPLETED("completed");

    /** Valor estable publicado en el contrato JSON. */
    private final String wireValue;

    NodeStatus(String serializedValue) {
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
