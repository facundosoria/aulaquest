package com.utn.tpi.roadmap.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.utn.tpi.roadmap.clients.backoffice.ParLevel;
import com.utn.tpi.roadmap.clients.courses.EffectiveCourseParameters;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;
import java.util.Map;

/** Parámetros efectivos que consume el editor de nodos. */
@SuppressWarnings({"PMD.CommentSize", "PMD.MissingStaticMethodInNonInstantiatableClass"})
public final class EffectiveParametersDtos {

    private EffectiveParametersDtos() {
    }

    /**
     * @param difficultyOptions XP por clave de PAR-01
     * @param levelCurve curva PAR-09 efectiva
     * @param maxRetries tope PAR-13, o null
     * @param resolutionTimeHours PAR-20 en horas, o null
     */
    @Schema(name = "EffectiveCourseParameters", description = "Parámetros efectivos de la cohorte")
    public record EffectiveParameters(
            @JsonProperty("difficulty_options")
            @Schema(description = "Claves de PAR-01 y su XP") Map<String, Integer> difficultyOptions,
            @JsonProperty("level_curve")
            @Schema(description = "Curva PAR-09 efectiva") List<LevelItem> levelCurve,
            @JsonProperty("max_retries")
            @Schema(description = "Tope PAR-13", nullable = true) Integer maxRetries,
            @JsonProperty("resolution_time_hours")
            @Schema(description = "Tiempo PAR-20 en horas", nullable = true) Integer resolutionTimeHours) {

        /**
         * Arma el DTO desde el valor efectivo.
         * @param values parámetros resueltos
         * @return el DTO de wire
         */
        public static EffectiveParameters from(EffectiveCourseParameters values) {
            return new EffectiveParameters(values.difficultyOptions(),
                    values.levelCurve().stream().map(LevelItem::from).toList(),
                    values.maxRetries(), values.resolutionTimeHours());
        }
    }

    /**
     * @param level número de nivel
     * @param xpRequired XP acumulado necesario
     */
    public record LevelItem(@JsonProperty("level") int level,
                            @JsonProperty("xp_required") int xpRequired) {
        static LevelItem from(ParLevel level) {
            return new LevelItem(level.level(), level.xpRequired());
        }
    }
}
