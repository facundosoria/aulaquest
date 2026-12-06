package ar.edu.utn.frc.tup.p4.shared.api.attempts;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Size;
import java.util.UUID;

/**
 * Body of a manual results publication for a node's closed attempts (#614).
 *
 * @param studentId optional student filter; {@code null} publishes the whole course
 * @param reason optional audit reason, capped at {@link AttemptReversalRequest#REASON_MAX_LENGTH}
 */
@SuppressWarnings("PMD.CommentSize")
@Schema(description = "Solicitud de publicacion manual de resultados de un nodo (#614)")
public record PublishAttemptResultsRequest(
        @Schema(description = "Alumno puntual a publicar; null publica todo el curso", nullable = true)
        @JsonProperty("student_id")
        UUID studentId,
        @Schema(description = "Motivo opcional de la publicacion manual", nullable = true)
        @Size(max = AttemptReversalRequest.REASON_MAX_LENGTH,
                message = "reason must not exceed {max} characters")
        String reason) {
}
