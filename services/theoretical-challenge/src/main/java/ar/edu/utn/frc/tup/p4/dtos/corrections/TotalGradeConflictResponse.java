package ar.edu.utn.frc.tup.p4.dtos.corrections;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * O-6: opciones de una nota total manual en conflicto, sin identidad del alumno.
 * @param attemptId id de entrega del intento; es el que se usa para resolver el conflicto
 * @param contentId contenido del profesor
 * @param currentGrade nota manual vigente, de 0 a 100
 * @param calculatedGrade nota candidata, de 0 a 100
 * @param gradeScale escala de presentacion del cuestionario
 */
@Schema(description = "Nota total manual en conflicto con un recalculo HU53")
public record TotalGradeConflictResponse(
        @JsonProperty("attempt_id") UUID attemptId,
        @JsonProperty("content_id") UUID contentId,
        @JsonProperty("current_grade") BigDecimal currentGrade,
        @JsonProperty("calculated_grade") BigDecimal calculatedGrade,
        @JsonProperty("grade_scale") int gradeScale) {
}
