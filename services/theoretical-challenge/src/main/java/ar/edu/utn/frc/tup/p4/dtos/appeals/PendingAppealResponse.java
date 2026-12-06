package ar.edu.utn.frc.tup.p4.dtos.appeals;

import ar.edu.utn.frc.tup.p4.dtos.corrections.CorrectionSuggestionResponse;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * HU122 - Una apelacion pendiente en la bandeja del docente. No lleva al alumno ni al intento (HU56, CI-75).
 *
 * @param appealId       la apelacion
 * @param correctionId   la respuesta, para ver su historial (HU34)
 * @param contentId      el contenido
 * @param statement      el enunciado
 * @param instructions   la consigna
 * @param answer         la respuesta del alumno
 * @param points         lo que vale la pregunta, sobre 100
 * @param previousPoints el puntaje apelado, sobre 100
 * @param gradeScale     la escala del contenido (HU71)
 * @param reason         el motivo del alumno
 * @param createdAt      cuando se apelo
 * @param suggestion     la sugerencia del Tema 07 que tuvo la correccion original, si hubo
 */
@Schema(description = "Una apelacion pendiente, sin datos del alumno")
public record PendingAppealResponse(
        @Schema(description = "Identificador de la apelacion") @JsonProperty("appeal_id") UUID appealId,
        @Schema(description = "Respuesta corregida, la misma de /corrections/{id}/history")
        @JsonProperty("correction_id") UUID correctionId,
        @Schema(description = "Contenido de la pregunta") @JsonProperty("content_id") UUID contentId,
        @Schema(description = "Enunciado de la pregunta") String statement,
        @Schema(description = "Consigna de la pregunta abierta", nullable = true) String instructions,
        @Schema(description = "Respuesta del alumno", nullable = true) String answer,
        @Schema(description = "Puntaje maximo de la pregunta, sobre 100", example = "25.00") BigDecimal points,
        @Schema(description = "Puntaje apelado, sobre 100", example = "10.00")
        @JsonProperty("previous_points") BigDecimal previousPoints,
        @Schema(description = "Escala en la que el profesor carga y lee la nota, 10 o 100", example = "100")
        @JsonProperty("grade_scale") int gradeScale,
        @Schema(description = "Motivo del alumno") String reason,
        @Schema(description = "Cuando se apelo") @JsonProperty("created_at") Instant createdAt,
        @Schema(description = "Sugerencia del Tema 07 de la correccion original; null si no hubo", nullable = true)
        CorrectionSuggestionResponse suggestion) {
}
