package ar.edu.utn.frc.tup.p4.dtos.attempts;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import tools.jackson.databind.JsonNode;

/**
 * HU79 - La respuesta que el alumno confirma en la pregunta actual del cuestionario del mago.
 *
 * <p>La opcion se indica por su posicion original ({@code selected_index}), como en cualquier
 * opcion multiple, no por el lugar en que se mostro.</p>
 *
 * @param itemVersionId la pregunta que contesta: tiene que ser la actual
 * @param response      la respuesta, por ejemplo {@code {"selected_index": 2}}
 */
@Schema(description = "HU79: la respuesta confirmada de la pregunta actual del mago")
public record WizardAnswerRequest(

        @Schema(description = "La pregunta que contesta: tiene que ser la actual", example = "812")
        @NotNull(message = "falta el item_version_id de la pregunta")
        @JsonProperty("item_version_id")
        Long itemVersionId,

        @Schema(implementation = Object.class, description = "La respuesta, por ejemplo {\"selected_index\": 2}")
        @NotNull(message = "falta la respuesta")
        @JsonProperty("response")
        JsonNode response) {
}
