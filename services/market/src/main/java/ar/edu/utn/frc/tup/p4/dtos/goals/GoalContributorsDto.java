package ar.edu.utn.frc.tup.p4.dtos.goals;

import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionMode;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;

import java.util.List;

/**
 * Who contributed to a goal and who did not, for the professors of the course
 * (US-9478). Only contributions with confirmed coins count.
 *
 * @param goalId identifier of the goal
 * @param contributionMode FREE or FIXED; in FIXED the contributors carry no
 *                         amount
 * @param contributors students with a confirmed contribution, oldest first
 * @param nonContributors students of the course without one; empty when
 *                        Cursos is not available
 * @param nonContributorsAvailable {@code false} when Cursos did not give the
 *                                 student list
 */
@Builder
@Schema(description = "Aportantes y no aportantes de una meta colectiva")
public record GoalContributorsDto(
        @JsonProperty("goal_id")
        @Schema(description = "Identificador de la meta", example = "1")
        Long goalId,

        @JsonProperty("contribution_mode")
        @Schema(description = "Modalidad de aporte de la meta", example = "FREE")
        GoalContributionMode contributionMode,

        @JsonProperty("contributors")
        @Schema(description = "Alumnos con aporte confirmado, del más antiguo al más nuevo")
        List<GoalContributorDto> contributors,

        @JsonProperty("non_contributors")
        @Schema(description = "Alumnos del curso sin aporte confirmado; vacío si Cursos "
                + "no está disponible")
        List<GoalNonContributorDto> nonContributors,

        @JsonProperty("non_contributors_available")
        @Schema(description = "false si Cursos no entregó la lista de alumnos", example = "true")
        boolean nonContributorsAvailable
) {
}
