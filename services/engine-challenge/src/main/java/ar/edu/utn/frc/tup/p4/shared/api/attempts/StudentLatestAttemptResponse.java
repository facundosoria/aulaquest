package ar.edu.utn.frc.tup.p4.shared.api.attempts;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;

/**
 * Ultimo intento de un alumno en un desafio, con la cantidad de intentos que hizo.
 *
 * @param studentId identificador del alumno
 * @param attemptCount cantidad de intentos del alumno en el desafio
 * @param latestAttempt ultimo intento del alumno
 */
@Schema(description = "Ultimo intento de un alumno en un desafio")
public record StudentLatestAttemptResponse(
        @Schema(description = "Identificador del alumno")
        @JsonProperty("student_id")
        UUID studentId,

        @Schema(description = "Cantidad de intentos del alumno en el desafio")
        @JsonProperty("attempt_count")
        int attemptCount,

        @Schema(description = "Ultimo intento del alumno")
        @JsonProperty("latest_attempt")
        CourseAttemptResponse latestAttempt) {
}
