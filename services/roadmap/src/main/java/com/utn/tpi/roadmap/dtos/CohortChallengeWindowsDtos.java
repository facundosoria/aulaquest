package com.utn.tpi.roadmap.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * DTOs de las ventanas de todos los desafíos de una cohorte (#452). El wire
 * es snake_case: cada campo compuesto se fija con {@code @JsonProperty}.
 */
@SuppressWarnings("PMD.CommentSize")
public interface CohortChallengeWindowsDtos {

    /**
     * Desafío de la cohorte con la ventana que da {@code /challenges/{id}/window}.
     * @param challengeId desafío del Motor
     * @param nodeId nodo del roadmap que lo abre
     * @param courseCohortId cohorte consultada
     * @param title título visible; null si el Motor no respondió
     * @param from apertura inclusiva; null si no tiene
     * @param until cierre exclusivo; null si no hay cierre global
     */
    @Schema(name = "CohortChallengeWindowItem",
            description = "Desafío de la cohorte con su ventana de fechas resuelta")
    record CohortChallengeWindowItem(
            @JsonProperty("challenge_id")
            @Schema(description = "Identificador del desafío", example = "3fa85f64-5717-4562-b3fc-2c963f66afa6")
            UUID challengeId,

            @JsonProperty("node_id")
            @Schema(description = "Nodo del roadmap que abre el desafío; uno por nodo si está en varios",
                    example = "a1b2c3d4-0000-4000-8000-000000000001")
            UUID nodeId,

            @JsonProperty("course_cohort_id")
            @Schema(description = "Cohorte consultada", example = "8c8b51c8-3b4d-4aeb-b86f-023fc6e7c12d")
            UUID courseCohortId,

            @JsonProperty("title")
            @Schema(description = "Título del desafío; null si el Motor no respondió", nullable = true,
                    example = "Bucles anidados")
            String title,

            @JsonProperty("from")
            @Schema(description = "Apertura inclusiva en UTC; null si está abierto desde el inicio",
                    nullable = true, example = "2026-10-15T08:00:00Z")
            OffsetDateTime from,

            @JsonProperty("until")
            @Schema(description = "Cierre exclusivo en UTC; null si no hay un cierre global para la cohorte",
                    nullable = true, example = "2026-10-22T23:59:59Z")
            OffsetDateTime until) {
    }
}
