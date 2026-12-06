package ar.edu.utn.frc.tup.p4.dtos.contents;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;

import java.util.List;
import java.util.Objects;

/**
 * El pedido de edicion de un cuestionario: el cuestionario completo y las preguntas guardadas que cambiaron.
 *
 * <p>Las preguntas de un cuestionario son copias propias (CI-72) y una copia sigue a su ultima version, asi
 * que editarla por el banco cambiaba el cuestionario vigente antes de guardar la edicion: si despues el
 * reemplazo se rechazaba, el cuestionario quedaba con la pregunta nueva y los puntajes viejos. Por eso los
 * cambios de las preguntas guardadas viajan aca y se aplican en la misma transaccion que el reemplazo.</p>
 *
 * @param content       el cuestionario completo, con las mismas reglas que al componer
 * @param questionEdits las preguntas guardadas que cambiaron; {@code null} o vacio si no cambio ninguna
 */
@Schema(description = "El cuestionario completo y las preguntas guardadas que cambiaron, que se aplican junto con "
        + "el reemplazo: si algo se rechaza, no cambia nada")
public record EditContentRequest(

        @Schema(description = "El cuestionario completo, con el mismo cuerpo y las mismas reglas que al componer. "
                + "Las preguntas editadas en question_edits van con el item_version_id que se leyo")
        @NotNull(message = "falta el cuestionario")
        @Valid
        @JsonProperty("content")
        ComposeContentRequest content,

        @Schema(description = "Las preguntas del cuestionario (sus copias, por item_id) que el profesor cambio. Cada "
                + "una pasa por las mismas reglas que editar una pregunta del banco. Opcional")
        @JsonProperty("question_edits")
        List<@NotNull(message = "hay una edicion de pregunta vacia") @Valid QuestionEdit> questionEdits) {

    /**
     * Las ediciones pedidas, o ninguna si no vino el campo.
     *
     * @return las ediciones de preguntas
     */
    @JsonIgnore
    public List<QuestionEdit> questionEditsOrEmpty() {
        return questionEdits == null ? List.of() : questionEdits;
    }

    /**
     * Dos ediciones de la misma pregunta dejarian sin definir cual vale.
     *
     * @return {@code true} si ninguna pregunta se edita dos veces
     */
    @JsonIgnore
    @AssertTrue(message = "hay una pregunta editada dos veces")
    public boolean isEachQuestionEditedOnce() {
        final List<Long> ids = questionEditsOrEmpty().stream()
                .filter(Objects::nonNull)
                .map(QuestionEdit::itemId)
                .filter(Objects::nonNull)
                .toList();
        return ids.stream().distinct().count() == ids.size();
    }
}
