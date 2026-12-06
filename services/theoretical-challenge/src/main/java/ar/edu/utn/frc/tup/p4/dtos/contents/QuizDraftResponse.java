package ar.edu.utn.frc.tup.p4.dtos.contents;

import io.swagger.v3.oas.annotations.media.Schema;
import com.fasterxml.jackson.annotation.JsonProperty;
import tools.jackson.databind.JsonNode;

import java.time.Instant;
import java.util.UUID;

/**
 * Creador de desafios: el borrador completo, con su contenido.
 *
 * @param courseCohortId el curso del borrador
 * @param createdAt      alta del borrador en UTC
 * @param updatedAt      ultimo guardado en UTC
 * @param content        el cuestionario como JSON libre
 */
public record QuizDraftResponse(
        @JsonProperty("course_cohort_id") UUID courseCohortId,
        @JsonProperty("created_at") Instant createdAt,
        @JsonProperty("updated_at") Instant updatedAt,
        @Schema(implementation = Object.class, description = "El cuestionario como JSON libre") JsonNode content) {
}
