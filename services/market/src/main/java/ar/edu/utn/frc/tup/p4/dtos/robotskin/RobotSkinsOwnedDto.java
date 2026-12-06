package ar.edu.utn.frc.tup.p4.dtos.robotskin;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

/**
 * Paid robot skins a student owns. The blue skin is free and never appears.
 *
 * @param owned canonical identifiers of the owned skins, cheapest first
 */
@Schema(description = "Skins de pago del robot que posee el alumno (la azul, gratuita, nunca aparece)")
public record RobotSkinsOwnedDto(
        @Schema(description = "Identificadores canonicos de las skins poseidas",
                example = "[\"ROBOT_SKIN_RED\"]")
        @JsonProperty("owned") List<String> owned) {
}
