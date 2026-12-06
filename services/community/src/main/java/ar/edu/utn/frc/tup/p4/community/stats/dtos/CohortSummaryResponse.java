package ar.edu.utn.frc.tup.p4.community.stats.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;

/**
 * Public community summary visible to cohort members.
 *
 * @param cohortId cohort measured
 * @param posts total visible posts in the cohort
 * @param participants distinct users who authored visible content
 * @param questionsUnanswered visible questions without a visible answer
 * @param medianFirstResponseSeconds median seconds to the first answer, null when not computable
 * @param activeParticipants7d distinct people active in the last 7 days
 */
@Schema(description = "Resumen de actividad publica de una cohorte visible para miembros")
@SuppressWarnings("PMD.CommentSize")
public record CohortSummaryResponse(
        @JsonProperty("cohort_id")
        @Schema(description = "Identificador de la cohorte", example = "b18b6fc8-4ec8-450a-8bf8-09fca0ff5020")
        UUID cohortId,

        @JsonProperty("posts")
        @Schema(description = "Cantidad de publicaciones visibles", example = "42")
        long posts,

        @JsonProperty("participants")
        @Schema(description = "Cantidad de personas que participaron en contenido visible", example = "17")
        long participants,

        @JsonProperty("questions_unanswered")
        @Schema(description = "Preguntas visibles sin respuesta visible", example = "3")
        long questionsUnanswered,

        @JsonProperty("median_first_response_seconds")
        @Schema(description = "Mediana de segundos hasta la primera respuesta; null si no hay respuestas o la "
                + "muestra es menor al minimo", example = "1800.0", nullable = true)
        Double medianFirstResponseSeconds,

        @JsonProperty("active_participants_7d")
        @Schema(description = "Personas activas en los ultimos 7 dias", example = "7")
        long activeParticipants7d
) {
}
