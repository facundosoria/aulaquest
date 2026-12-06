package ar.edu.utn.frc.tup.p4.dtos.goals;

import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionStatus;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;

import java.math.BigDecimal;

/**
 * A student with a confirmed contribution to a goal, as the professor sees it
 * (US-9478).
 *
 * @param studentId identifier of the contributing student
 * @param displayName name from Cursos, {@code null} when Cursos did not answer
 * @param status status of the contribution
 * @param confirmedAmount confirmed coins, present only in FREE goals and
 *                        omitted from the JSON in FIXED goals
 */
@Builder
@Schema(description = "Alumno con un aporte confirmado a la meta")
public record GoalContributorDto(
        @JsonProperty("student_id")
        @Schema(description = "Identificador del alumno", example = "usr-1001")
        String studentId,

        @JsonProperty("display_name")
        @Schema(description = "Nombre del alumno según Cursos; null si Cursos no respondió",
                example = "Ana Pérez", nullable = true)
        String displayName,

        @JsonProperty("status")
        @Schema(description = "Estado del aporte", example = "HELD")
        GoalContributionStatus status,

        @JsonProperty("confirmed_amount")
        @JsonInclude(JsonInclude.Include.NON_NULL)
        @Schema(description = "Monedas confirmadas del alumno; solo en metas FREE, "
                + "se omite en metas FIXED", example = "100.00")
        BigDecimal confirmedAmount
) {
}
