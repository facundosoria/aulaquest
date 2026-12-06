package ar.edu.utn.frc.tup.p4.dtos.contents;

import ar.edu.utn.frc.tup.p4.dtos.item.ItemRequestDto;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

/**
 * El cambio de una pregunta guardada de un cuestionario que se edita.
 *
 * @param itemId   la copia de la pregunta, tal como la informa la lectura para editar
 * @param question los datos nuevos, con el mismo cuerpo que editar una pregunta del banco
 */
@Schema(description = "Los datos nuevos de una pregunta guardada del cuestionario")
public record QuestionEdit(

        @Schema(description = "La copia de la pregunta (item_id de la lectura para editar). Tiene que ser una "
                + "pregunta del cuestionario que se edita y seguir en items", example = "42")
        @NotNull(message = "falta el item_id de la pregunta editada")
        @JsonProperty("item_id")
        Long itemId,

        @Schema(description = "Los datos nuevos, con el mismo cuerpo y las mismas reglas que editar una pregunta "
                + "del banco (incluidos recalculation_confirmed y reason)")
        @NotNull(message = "faltan los datos de la pregunta editada")
        @Valid
        @JsonProperty("question")
        ItemRequestDto question) {
}
