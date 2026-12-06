package ar.edu.utn.frc.tup.p4.dtos.attempts;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * HU79 - El resultado de confirmar una pregunta del cuestionario del mago: si acerto, nunca cual
 * era la correcta, y si quedan preguntas.
 *
 * @param itemVersionId la pregunta confirmada
 * @param correct       si la respuesta es correcta
 * @param position      la posicion de la pregunta confirmada, desde 1
 * @param total         cuantas preguntas tiene el cuestionario
 * @param finished      si con esta confirmacion ya respondio todas
 */
@Schema(description = "HU79: el resultado de confirmar una pregunta del mago")
public record WizardAnswerResponse(

        @Schema(description = "La pregunta confirmada", example = "812")
        @JsonProperty("item_version_id")
        Long itemVersionId,

        @Schema(description = "Si la respuesta es correcta. Nunca se informa cual era la correcta. El mago siempre lo "
                + "informa: correction_release no lo oculta (excepcion de HU74)", example = "true")
        @JsonProperty("correct")
        boolean correct,

        @Schema(description = "Posicion de la pregunta confirmada, desde 1", example = "3")
        @JsonProperty("position")
        int position,

        @Schema(description = "Cantidad de preguntas del cuestionario", example = "5")
        @JsonProperty("total")
        int total,

        @Schema(description = "Si con esta confirmacion ya respondio todas las preguntas", example = "false")
        @JsonProperty("finished")
        boolean finished) {
}
