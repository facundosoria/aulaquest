package com.utn.tpi.roadmap.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.models.WindowStatus;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.util.UUID;

/**
 * DTOs del calendario de desafíos del alumno (#447). El wire es snake_case:
 * cada campo se fija con {@code @JsonProperty}.
 */
@SuppressWarnings("PMD.CommentSize")
public interface ChallengeCalendarDtos {

    /**
     * Desafío del roadmap del alumno con su ventana efectiva. Un desafío que
     * está en varios nodos sale una vez por nodo.
     * @param nodeId nodo del roadmap
     * @param challengeId desafío del Motor vinculado al nodo; en un nodo RECOVERY el gate
     *                    puede abrir otro desafío del mismo pool
     * @param courseCohortId cohorte consultada
     * @param roadmapId roadmap del nodo
     * @param name nombre visible del nodo
     * @param type tipo del nodo
     * @param mandatory si es obligatorio
     * @param sectionId unidad del nodo
     * @param sectionName nombre de la unidad
     * @param availableFrom apertura efectiva (unidad, nodo y Courses), inclusiva; null = sin apertura
     * @param availableUntil cierre efectivo, exclusivo; null = sin cierre
     * @param windowStatus upcoming, open, closed o completed, para este alumno
     */
    @Schema(name = "ChallengeWindowItem", description = "Desafío del alumno con su ventana efectiva")
    record ChallengeWindowItem(
            @JsonProperty("node_id") UUID nodeId,
            @JsonProperty("challenge_id") UUID challengeId,
            @JsonProperty("course_cohort_id") UUID courseCohortId,
            @JsonProperty("roadmap_id") UUID roadmapId,
            @JsonProperty("name") String name,
            @JsonProperty("type") NodeType type,
            @JsonProperty("mandatory") boolean mandatory,
            @JsonProperty(WireNames.SECTION_ID) UUID sectionId,
            @JsonProperty("section_name") String sectionName,
            @JsonProperty(WireNames.AVAILABLE_FROM) Instant availableFrom,
            @JsonProperty(WireNames.AVAILABLE_UNTIL) Instant availableUntil,
            @JsonProperty("window_status") WindowStatus windowStatus) {
    }
}
