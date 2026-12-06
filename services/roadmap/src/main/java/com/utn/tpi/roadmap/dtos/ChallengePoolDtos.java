package com.utn.tpi.roadmap.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.UUID;

/**
 * DTOs del pool de desafíos publicados del Motor para el editor (HU-47).
 * El wire es snake_case: cada campo se fija con {@code @JsonProperty}.
 */
@SuppressWarnings("PMD.CommentSize")
public interface ChallengePoolDtos {

    /**
     * Desafío publicado candidato a asignar en el roadmap.
     * @param challengeId identificador del desafío en el Motor
     * @param type tipo del desafío ({@code PRACTICAL} o {@code THEORETICAL})
     * @param title título visible
     * @param difficulty dificultad informada por el Motor; puede faltar
     * @param authorId autor del desafío en el Motor
     * @param courseCohortId cohorte dueña del desafío; null si el Motor no la expone
     * @param canEditContent true si el docente autenticado puede editar el contenido
     */
    @Schema(name = "ChallengePoolItem", description = "Desafío publicado del Motor candidato para el roadmap")
    record ChallengePoolItem(
            @JsonProperty("challenge_id") UUID challengeId,
            @JsonProperty("type") String type,
            @JsonProperty("title") String title,
            @JsonProperty("difficulty") String difficulty,
            @JsonProperty("author_id") UUID authorId,
            @JsonProperty("course_cohort_id") UUID courseCohortId,
            @JsonProperty("can_edit_content") boolean canEditContent) {
    }
}
