package com.utn.tpi.roadmap.dtos;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;
import java.util.UUID;

/** Contrato compacto de salud del alumno (avance, XP, vidas y racha). */
@JsonInclude(JsonInclude.Include.ALWAYS)
@SuppressWarnings("PMD.CommentSize")
public interface HealthDtos {

    /** @param studentId alumno
     * @param courseId cohorte
     * @param roadmapId roadmap principal
     * @param progress progreso de nodos
     * @param xp XP y nivel
     * @param lives vidas, o null si Accounting falla
     * @param streak racha actual y máxima; se expone siempre
     * @param generatedAt instante */
    record StudentHealth(@JsonProperty("student_id") UUID studentId,
                         @JsonProperty("course_id") UUID courseId,
                         @JsonProperty("roadmap_id") UUID roadmapId,
                         @JsonProperty("progress") Progress progress,
                         @JsonProperty("xp") Xp xp,
                         @JsonInclude(JsonInclude.Include.ALWAYS) @JsonProperty("lives") Lives lives,
                         @JsonInclude(JsonInclude.Include.ALWAYS) @JsonProperty("streak") Streak streak,
                         @JsonProperty("generated_at") Instant generatedAt) {
    }

    /**
     * Nodos completados sobre el total visible para el alumno.
     * @param completedNodes cantidad de nodos completados
     * @param totalNodes cantidad total de nodos visibles
     * @param progressPct porcentaje de avance entre cero y cien
     */
    record Progress(@JsonProperty("completed_nodes") int completedNodes,
                    @JsonProperty("total_nodes") int totalNodes,
                    @JsonProperty("progress_pct") double progressPct) {
    }

    /** @param total XP total
     * @param level nivel actual
     * @param currentLevelXp XP del nivel actual
     * @param nextLevelXp XP del siguiente nivel
     * @param xpToNextLevel XP restante
     * @param maxLevel indica nivel máximo */
    record Xp(@JsonProperty("total") long total,
              @JsonProperty("level") int level,
              @JsonProperty("current_level_xp") long currentLevelXp,
              @JsonProperty("next_level_xp") Long nextLevelXp,
              @JsonProperty("xp_to_next_level") Long xpToNextLevel,
              @JsonProperty("max_level") boolean maxLevel) {
    }

    /**
     * Vidas vigentes de Accounting y proyección local de recuperación.
     * @param current cantidad actual de vidas
     * @param recoveryPending indica si hay una recuperación pendiente
     */
    record Lives(@JsonProperty("current") int current,
                 @JsonProperty("recovery_pending") boolean recoveryPending) {
    }

    /**
     * Racha actual y máxima de Roadmap; se expone siempre.
     * @param current racha actual
     * @param max racha máxima
     */
    record Streak(@JsonProperty("current") int current, @JsonProperty("max") int max) {
    }
}
