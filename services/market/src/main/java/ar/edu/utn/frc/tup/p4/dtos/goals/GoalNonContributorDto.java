package ar.edu.utn.frc.tup.p4.dtos.goals;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;

/**
 * A student of the course without a confirmed contribution to a goal
 * (US-9478).
 *
 * @param studentId identifier of the student
 * @param displayName name from Cursos, {@code null} when Cursos has none
 */
@Builder
@Schema(description = "Alumno del curso sin aporte confirmado a la meta")
public record GoalNonContributorDto(
        @JsonProperty("student_id")
        @Schema(description = "Identificador del alumno", example = "usr-1002")
        String studentId,

        @JsonProperty("display_name")
        @Schema(description = "Nombre del alumno según Cursos", example = "Luis Gómez",
                nullable = true)
        String displayName
) {
}
