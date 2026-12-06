package com.utn.tpi.roadmap.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * DTOs de nivel del alumno en el curso (HU-38).
 */
@SuppressWarnings("PMD.CommentSize")
public interface LevelDtos {

    /**
     * Nivel actual del alumno en el curso y distancia al siguiente nivel.
     * @param level nivel alcanzado en la curva (1..N)
     * @param totalXp XP total acumulado en el curso
     * @param currentLevelXp XP base requerido para el nivel actual
     * @param nextLevelXp XP para el siguiente nivel; null en nivel máximo
     * @param xpToNextLevel XP restante para siguiente nivel; null en nivel máximo
     * @param maxLevel indica si el alumno alcanzó el nivel máximo de la curva
     */
    record StudentLevel(int level, @JsonProperty("total_xp") long totalXp,
                        @JsonProperty("current_level_xp") long currentLevelXp,
                        @JsonProperty("next_level_xp") Long nextLevelXp,
                        @JsonProperty("xp_to_next_level") Long xpToNextLevel,
                        @JsonProperty("max_level") boolean maxLevel) {
    }
}
