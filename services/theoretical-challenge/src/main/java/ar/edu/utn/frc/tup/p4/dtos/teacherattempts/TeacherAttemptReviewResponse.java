package ar.edu.utn.frc.tup.p4.dtos.teacherattempts;

import ar.edu.utn.frc.tup.p4.dtos.attempts.AttemptReviewQuestion;
import ar.edu.utn.frc.tup.p4.models.AttemptResultStatus;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * D22 - El intento de un alumno como lo ve el profesor dueno del contenido: sus respuestas, el puntaje que
 * haya y la clave de cada pregunta objetiva. Las preguntas tienen la misma forma que la revision del alumno
 * (HU74).
 *
 * @param attemptId  el intento del motor
 * @param studentId  el alumno; null solo en un despacho del motor sin borrador (HU16-CA5)
 * @param status     el estado del intento, el mismo que {@code result}
 * @param grade      la nota sobre 100; null salvo con {@code GRADED}
 * @param gradeScale la escala en la que se muestran la nota y los puntajes, 10 o 100 (HU71)
 * @param closedAt   cuando se entrego
 * @param questions  una entrada por pregunta, en el orden del contenido
 * @param annulled   true si el profesor anulo el intento entero por integridad (ANNUL_ATTEMPT)
 */
@Schema(description = "Intento de un alumno visto por el profesor dueno del contenido (D22)")
public record TeacherAttemptReviewResponse(
        @JsonProperty("attempt_id") UUID attemptId,
        @Schema(types = {"string", "null"}, description = "El alumno; null solo en un despacho del motor sin borrador")
        @JsonProperty("student_id") String studentId,
        @Schema(description = "UNDER_REVIEW, GRADED, NO_ANSWERS o CORRECTION_EXPIRED, como en result")
        AttemptResultStatus status,
        @Schema(types = {"number", "null"}, description = "Nota sobre 100; solo con GRADED", example = "87.55")
        BigDecimal grade,
        @Schema(description = "Escala de presentacion, 10 o 100 (HU71)", example = "10")
        @JsonProperty("grade_scale") int gradeScale,
        @Schema(description = "Cuando se entrego")
        @JsonProperty("closed_at") Instant closedAt,
        @Schema(description = "Las preguntas con la respuesta del alumno, el puntaje y la clave de las objetivas")
        List<AttemptReviewQuestion> questions,
        @Schema(description = "True si el profesor anulo el intento entero por integridad (ANNUL_ATTEMPT)")
        @JsonProperty("annulled") boolean annulled) {
}
