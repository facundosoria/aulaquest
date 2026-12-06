package com.utn.tpi.roadmap.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.utn.tpi.roadmap.models.LivesPolicy;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.models.WindowStatus;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.util.UUID;

/**
 * DTOs de los próximos desafíos del alumno (widget del Home). El wire es
 * snake_case: cada campo se fija con {@code @JsonProperty}.
 */
@SuppressWarnings("PMD.CommentSize")
public interface UpcomingChallengeDtos {

    /**
     * Desafío con fecha que abre pronto o que está abierto con cierre conocido.
     * @param nodeId nodo del roadmap
     * @param challengeId desafío del Motor vinculado al nodo; en un nodo RECOVERY el gate
     *                    puede abrir otro desafío del mismo pool
     * @param roadmapId roadmap del nodo
     * @param name nombre visible del nodo
     * @param type tipo del nodo
     * @param difficulty dificultad, o null
     * @param description descripción, o null
     * @param mandatory si es obligatorio
     * @param livesPolicy política de vidas del nodo
     * @param timeLimitMinutes tiempo límite; null = sin límite
     * @param allowedRetries intentos permitidos; null = sin límite
     * @param sectionId unidad del nodo
     * @param sectionName nombre de la unidad
     * @param availableFrom apertura efectiva (sección, nodo y Courses); null = ya abierto sin fecha
     * @param availableUntil cierre efectivo, exclusivo; null = sin cierre
     * @param windowStatus upcoming u open
     */
    @Schema(name = "UpcomingChallengeItem", description = "Próximo desafío del alumno con su ventana efectiva")
    record UpcomingChallengeItem(
            @JsonProperty("node_id") UUID nodeId,
            @JsonProperty("challenge_id") UUID challengeId,
            @JsonProperty("roadmap_id") UUID roadmapId,
            @JsonProperty("name") String name,
            @JsonProperty("type") NodeType type,
            @JsonProperty("difficulty") String difficulty,
            @JsonProperty("description") String description,
            @JsonProperty("mandatory") boolean mandatory,
            @JsonProperty("lives_policy") LivesPolicy livesPolicy,
            @JsonProperty("time_limit_minutes") Integer timeLimitMinutes,
            @JsonProperty("allowed_retries") Integer allowedRetries,
            @JsonProperty(WireNames.SECTION_ID) UUID sectionId,
            @JsonProperty("section_name") String sectionName,
            @JsonProperty(WireNames.AVAILABLE_FROM) Instant availableFrom,
            @JsonProperty(WireNames.AVAILABLE_UNTIL) Instant availableUntil,
            @JsonProperty("window_status") WindowStatus windowStatus) {
    }
}
