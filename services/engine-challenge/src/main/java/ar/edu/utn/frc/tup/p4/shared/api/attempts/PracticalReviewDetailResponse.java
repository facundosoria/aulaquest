package ar.edu.utn.frc.tup.p4.shared.api.attempts;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import tools.jackson.databind.JsonNode;

/**
 * Technical detail of the practical correction behind an attempt result (#316). The technical
 * quality and verdict are Tema 05's reading, never the academic grade the engine computes.
 *
 * @param status technical correction status
 * @param technicalVerdict Tema 05 pass/fail reading, or null
 * @param technicalQuality Tema 05 technical score, or null
 * @param scoreMax scale of the technical score
 * @param reason why the correction was not a plain success, or null
 * @param feedback plain feedback lines, or null
 * @param feedbackItems structured findings
 * @param dimensions weighted dimensions with their student-safe evidence, as Tema 05 publishes them
 * @param rubric rubric the correction was scored with, as Tema 05 publishes it, or null
 * @param submittedSha evaluated commit, or null
 * @param evaluatedAt creation instant of the correction
 */
@SuppressWarnings("PMD.CommentSize")
@Schema(description = "Detalle tecnico de la correccion practica que fijo el resultado (#316)")
public record PracticalReviewDetailResponse(
        @Schema(description = "Estado tecnico de la correccion")
        String status,
        @Schema(description = "Lectura aprobado/no aprobado de Practicos; no es el veredicto academico")
        @JsonProperty("technical_verdict")
        String technicalVerdict,
        @Schema(description = "Calidad tecnica 0-100 de Practicos; no es la nota academica")
        @JsonProperty("technical_quality")
        BigDecimal technicalQuality,
        @Schema(description = "Escala de la calidad tecnica")
        @JsonProperty("score_max")
        int scoreMax,
        @Schema(description = "Motivo cuando la correccion no fue un exito simple")
        String reason,
        @Schema(description = "Feedback en texto, una linea por entrada")
        List<String> feedback,
        @Schema(description = "Hallazgos estructurados")
        @JsonProperty("feedback_items")
        List<FeedbackItemResponse> feedbackItems,
        @Schema(description = "Dimensiones ponderadas con su evidencia, tal como las publica Practicos")
        JsonNode dimensions,
        @Schema(description = "Rubrica con la que se corrigio, tal como la publica Practicos")
        JsonNode rubric,
        @Schema(description = "Commit evaluado")
        @JsonProperty("submitted_sha")
        String submittedSha,
        @Schema(description = "Momento en que se creo la correccion")
        @JsonProperty("evaluated_at")
        Instant evaluatedAt) {
}
