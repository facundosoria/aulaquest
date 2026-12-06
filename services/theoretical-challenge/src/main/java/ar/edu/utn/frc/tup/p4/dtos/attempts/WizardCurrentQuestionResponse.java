package ar.edu.utn.frc.tup.p4.dtos.attempts;

import ar.edu.utn.frc.tup.p4.dtos.contents.StudentContentResponse;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * HU79 - La pregunta en la que esta el alumno en un cuestionario del mago, sin las siguientes.
 *
 * <p>Con {@code finished} en {@code true} ya confirmo todas: no hay pregunta y el front pasa al
 * resultado del intento.</p>
 *
 * @param position la posicion de la pregunta actual, desde 1; con el cuestionario terminado, el total
 * @param total    cuantas preguntas tiene el cuestionario
 * @param finished si ya confirmo todas las preguntas
 * @param question la pregunta actual sin la clave de correccion, o {@code null} si termino
 */
@Schema(description = "HU79: la pregunta actual del cuestionario del mago, sin las siguientes")
public record WizardCurrentQuestionResponse(

        @Schema(description = "Posicion de la pregunta actual, desde 1; con el cuestionario terminado, el total",
                example = "3")
        @JsonProperty("position")
        int position,

        @Schema(description = "Cantidad de preguntas del cuestionario", example = "5")
        @JsonProperty("total")
        int total,

        @Schema(description = "Si ya confirmo todas las preguntas: no hay pregunta y corresponde mostrar el resultado",
                example = "false")
        @JsonProperty("finished")
        boolean finished,

        @Schema(description = "La pregunta actual, sin la clave de correccion; null si el cuestionario termino")
        @JsonProperty("question")
        StudentContentResponse.Question question) {
}
