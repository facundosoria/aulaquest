package com.utn.tpi.roadmap.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Ventana de disponibilidad de un desafío para una cohorte (comunidad, #269).
 * Resuelve from y until consolidando las restricciones de unidad y nodo.
 * @param challengeId desafío consultado
 * @param courseCohortId cohorte consultada
 * @param from momento desde el cual está abierto el desafío; null si no tiene apertura diferida
 * @param until momento desde el cual nadie de la cohorte puede abrir un intento; null si no
 *              hay un cierre global. Las ventanas condicionadas por comisión las evalúa el gate.
 */
@SuppressWarnings("PMD.CommentSize")
@Schema(name = "ChallengeWindowResponse",
        description = "Ventana de fechas de apertura y cierre de un desafío en una cohorte")
public record ChallengeWindowResponse(
        @JsonProperty("challenge_id")
        @Schema(description = "Identificador del desafío", example = "3fa85f64-5717-4562-b3fc-2c963f66afa6")
        UUID challengeId,

        @JsonProperty("course_cohort_id")
        @Schema(description = "Identificador de la cohorte del curso", example = "8c8b51c8-3b4d-4aeb-b86f-023fc6e7c12d")
        UUID courseCohortId,

        @JsonProperty("from")
        @Schema(description = "Apertura inclusiva con zona horaria; null si está abierto desde el inicio",
                nullable = true, example = "2026-10-15T08:00:00Z")
        OffsetDateTime from,

        @JsonProperty("until")
        @Schema(description = "Cierre exclusivo con zona horaria; null si no hay un cierre global. "
                + "Las ventanas condicionadas por comisión las evalúa el gate por alumno",
                nullable = true, example = "2026-10-22T23:59:59Z")
        OffsetDateTime until) {
}
