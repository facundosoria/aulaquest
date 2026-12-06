package com.utn.tpi.roadmap.models;

import com.fasterxml.jackson.annotation.JsonValue;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Zona de una posición del ranking (HU-24, RF-RNK-09): decil superior,
 * decil inferior o ninguna. Sin el mínimo de inscriptos siempre es
 * {@code NONE}.
 */
@Schema(description = "Zona de la posición en el ranking")
public enum RankingZone {

    /** Fuera de los deciles, o cohorte sin el mínimo de inscriptos. */
    NONE("none"),

    /** Decil superior. */
    P90("p90"),

    /** Decil inferior. */
    P10("p10");

    /** Valor estable publicado en el contrato JSON. */
    private final String wireValue;

    RankingZone(String serializedValue) {
        wireValue = serializedValue;
    }

    /**
     * Valor de la zona.
     * @return nombre en minúsculas
     */
    @JsonValue
    public String value() {
        return wireValue;
    }
}
