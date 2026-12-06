package ar.edu.utn.frc.tup.p4.dtos.goals;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;

import java.util.List;

/**
 * Contributors of a goal for the students of the course (DEC-048): who
 * contributed and how much, oldest contribution first.
 *
 * @param goalId goal identifier
 * @param contributors contributors with confirmed coins, oldest first
 */
@Builder
@Schema(description = "Aportantes de una meta colectiva para los alumnos del curso")
public record GoalContributorsSummaryDto(
        @JsonProperty("goal_id")
        @Schema(description = "Identificador de la meta", example = "1")
        Long goalId,

        @JsonProperty("contributors")
        @Schema(description = "Alumnos con aporte confirmado, del más antiguo al más nuevo")
        List<GoalContributorSummaryDto> contributors
) {
}
