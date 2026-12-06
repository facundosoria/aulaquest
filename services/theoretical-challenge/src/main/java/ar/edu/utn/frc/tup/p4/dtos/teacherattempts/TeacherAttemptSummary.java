package ar.edu.utn.frc.tup.p4.dtos.teacherattempts;

import ar.edu.utn.frc.tup.p4.models.AttemptResultStatus;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * D22 - Una entrega de un contenido del profesor, con su alumno.
 *
 * @param attemptId el intento del motor
 * @param studentId el alumno; null solo en un despacho del motor sin borrador (HU16-CA5)
 * @param status    el estado del intento, el mismo que {@code result}
 * @param grade     la nota sobre 100; null salvo con {@code GRADED}
 * @param closedAt  cuando se entrego
 */
@Schema(description = "Entrega de un contenido del profesor, con el alumno que la hizo (D22)")
public record TeacherAttemptSummary(
        @JsonProperty("attempt_id") UUID attemptId,
        @Schema(types = {"string", "null"}, description = "El alumno; null solo en un despacho del motor sin borrador")
        @JsonProperty("student_id") String studentId,
        @Schema(description = "UNDER_REVIEW, GRADED, NO_ANSWERS o CORRECTION_EXPIRED, como en result")
        AttemptResultStatus status,
        @Schema(types = {"number", "null"}, description = "Nota sobre 100; solo con GRADED", example = "87.55")
        BigDecimal grade,
        @Schema(description = "Cuando se entrego")
        @JsonProperty("closed_at") Instant closedAt) {
}
