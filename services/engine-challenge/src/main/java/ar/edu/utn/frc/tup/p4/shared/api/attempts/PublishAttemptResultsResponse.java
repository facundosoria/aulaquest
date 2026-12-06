package ar.edu.utn.frc.tup.p4.shared.api.attempts;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;

/**
 * Outcome of a manual results publication for a node (#614).
 *
 * @param courseId course cohort identifier
 * @param nodeId roadmap node identifier
 * @param challengeId challenge identifier
 * @param studentId student filter when scoped to one student, or {@code null}
 * @param publishedAttempts number of attempts published by this call
 * @param publishedAt instant recorded on the published attempts
 */
@SuppressWarnings("PMD.CommentSize")
@Schema(description = "Resultado de la publicacion manual de notas de un nodo (#614)")
public record PublishAttemptResultsResponse(
        @Schema(description = "Curso o cohorte del nodo")
        @JsonProperty("course_id")
        UUID courseId,
        @Schema(description = "Nodo del roadmap")
        @JsonProperty("node_id")
        UUID nodeId,
        @Schema(description = "Desafio del nodo")
        @JsonProperty("challenge_id")
        UUID challengeId,
        @Schema(description = "Alumno publicado, o null si fue para todo el curso", nullable = true)
        @JsonProperty("student_id")
        UUID studentId,
        @Schema(description = "Cantidad de intentos publicados en esta llamada")
        @JsonProperty("published_attempts")
        int publishedAttempts,
        @Schema(description = "Instante de publicacion")
        @JsonProperty("published_at")
        Instant publishedAt) {
}
