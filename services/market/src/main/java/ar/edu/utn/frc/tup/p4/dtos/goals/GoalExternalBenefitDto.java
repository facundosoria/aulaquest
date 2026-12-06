package ar.edu.utn.frc.tup.p4.dtos.goals;

import ar.edu.utn.frc.tup.p4.entities.GoalEntity;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Builder;

/**
 * Details of an external benefit managed directly by the professor (D4, D10).
 *
 * @param title display title of the external benefit (1 to 150 characters)
 * @param description optional description explaining the external benefit
 * @param icon optional icon key ({@link #ICON_PATTERN}); {@code null} if none
 */
@Builder
@Schema(description = "Detalle del beneficio externo gestionado por el profesor")
public record GoalExternalBenefitDto(
        @NotBlank
        @Size(min = 1, max = GoalEntity.TITLE_LENGTH)
        @JsonProperty("title")
        @Schema(description = "Título del beneficio externo", example = "Puntos extra en el parcial")
        String title,

        @Size(max = GoalEntity.DESCRIPTION_LENGTH)
        @JsonProperty("description")
        @Schema(description = "Descripción detallada del beneficio externo",
                example = "Suma 1 punto en la nota final del primer parcial para todos los aportantes")
        String description,

        @Pattern(regexp = GoalExternalBenefitDto.ICON_PATTERN,
                message = "El ícono debe ser uno de los valores permitidos.")
        @JsonProperty("icon")
        @Schema(description = "Ícono opcional del beneficio externo; si es nulo el cliente muestra el trofeo",
                example = "trophy", nullable = true,
                allowableValues = {"shield", "heart", "xp", "xp-boost", "coins-boost", "coin", "ai-token", "chest",
                        "chest-cheap", "chest-iron", "chest-emerald", "chest-coins", "chest-hearts", "fire",
                        "trophy"})
        String icon
) {

    /** Allowed icon keys as a regular expression; a {@code null} icon skips validation. */
    public static final String ICON_PATTERN = "shield|heart|xp|xp-boost|coins-boost|coin|ai-token|chest|chest-cheap"
            + "|chest-iron|chest-emerald|chest-coins|chest-hearts|fire|trophy";
}
