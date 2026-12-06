package ar.edu.utn.frc.tup.p4.shared.api.attempts;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Resumen del seguimiento de entregas de un desafio en un curso, segun el ultimo intento de cada alumno.
 *
 * @param studentsWithAttempts alumnos con al menos un intento
 * @param solving alumnos cuyo ultimo intento esta en preparacion o en curso
 * @param pending alumnos cuyo ultimo intento espera correccion
 * @param finished alumnos cuyo ultimo intento termino
 */
@SuppressWarnings("PMD.CommentSize")
@Schema(description = "Resumen del seguimiento de entregas de un desafio")
public record ChallengeTrackingSummaryResponse(
        @Schema(description = "Alumnos con al menos un intento")
        @JsonProperty("students_with_attempts")
        int studentsWithAttempts,

        @Schema(description = "Alumnos cuyo ultimo intento esta en preparacion o en curso")
        int solving,

        @Schema(description = "Alumnos cuyo ultimo intento espera correccion")
        int pending,

        @Schema(description = "Alumnos cuyo ultimo intento termino")
        int finished) {
}
