package ar.edu.utn.frc.tup.p4.dtos.contents;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;
import java.util.UUID;

/**
 * Creador de desafios: lo que se guardo del borrador, sin su contenido.
 *
 * @param courseCohortId el curso del borrador
 * @param createdAt      alta del borrador en UTC
 * @param updatedAt      ultimo guardado en UTC
 */
public record QuizDraftSummary(
        @JsonProperty("course_cohort_id") UUID courseCohortId,
        @JsonProperty("created_at") Instant createdAt,
        @JsonProperty("updated_at") Instant updatedAt) {
}
