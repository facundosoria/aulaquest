package ar.edu.utn.frc.tup.p4.dtos.contents;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Alcance del recalculo si se confirma la ponderacion.
 *
 * <p>No coincide con {@code submitted_attempts} de la vista de edicion: ese cuenta las entregas de todas las
 * versiones; este, solo las de esta version que tienen respuestas guardadas, que son las que se recalculan.</p>
 *
 * @param affectedCount entregas elegibles no vacias
 */
public record ContentPointsImpactResponse(
        @Schema(description = "Entregas de esta version con respuestas guardadas que se recalcularian; no incluye "
                + "entregas vacias ni de otras versiones, a diferencia de submitted_attempts", example = "3")
        @JsonProperty("affected_count") long affectedCount) {
}
