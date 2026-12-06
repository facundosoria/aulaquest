package com.utn.tpi.roadmap.models;

import com.fasterxml.jackson.annotation.JsonValue;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Criterio que resolvió un empate de XP entre dos filas vecinas del ranking
 * (HU-25, CA4), en el orden de la cascada de RF-RNK-11.
 */
@Schema(description = "Criterio que resolvió el empate de XP de la fila")
public enum RankingTiebreakCriterion {

    /** Se definió por cantidad de insignias. */
    BADGES("badges"),

    /** Se definió por vidas perdidas históricas. */
    LOST_LIVES("lost_lives"),

    /** Se definió por ejercicios superados. */
    COMPLETED_EXERCISES("completed_exercises"),

    /** Se definió por quién llegó antes a su XP (último movimiento, al segundo). */
    REACHED_FIRST("reached_first"),

    /** Iguales en todos los criterios: comparten el puesto. */
    SHARED("shared");

    /** Valor estable publicado en el contrato JSON. */
    private final String wireValue;

    RankingTiebreakCriterion(String serializedValue) {
        wireValue = serializedValue;
    }

    /**
     * Valor del criterio.
     * @return nombre en minúsculas
     */
    @JsonValue
    public String value() {
        return wireValue;
    }
}
