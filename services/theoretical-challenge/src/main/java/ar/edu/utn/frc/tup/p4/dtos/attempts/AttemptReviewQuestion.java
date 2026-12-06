package ar.edu.utn.frc.tup.p4.dtos.attempts;

import ar.edu.utn.frc.tup.p4.models.QuestionOutcome;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.util.List;

/**
 * HU74 (tarea #8195) - Una pregunta de la revision del intento: lo que contesto el alumno, cuanto obtuvo y,
 * solo cuando la correccion termino, la clave.
 *
 * @param position        el orden de la pregunta en el contenido, desde 1
 * @param itemVersionId   la version de la pregunta, la misma que trae {@code student-view}
 * @param statement       el enunciado; en una calculada, con los valores sorteados de este intento
 * @param type            el tipo de pregunta
 * @param answered        si el alumno dejo una respuesta; si no, {@code studentResponse} es null
 * @param studentResponse la respuesta congelada al entregar, tal como se guardo; null tambien si la revision no muestra
 *                        las respuestas del alumno (HU74: {@code submitted_answers_visible} false)
 * @param outcome         como le fue; {@code PENDING} mientras no tiene puntaje
 * @param pointsObtained  lo obtenido, sobre 100; null si todavia no tiene puntaje
 * @param pointsPossible  lo que valia, sobre 100
 * @param correctAnswer   la clave de correccion; null mientras la correccion no termino y en las abiertas
 * @param gradingItemVersionId la version usada por la clave, solo cuando se revela
 * @param gradingPayload el payload de esa version, solo cuando se revela
 * @param gradingResponse la respuesta del alumno traducida a esa version, solo cuando se revela
 * @param blanks          el resultado por hueco; solo en CLOZE con la clave revelada
 * @param teacherFeedback HU121: la devolucion que confirmo el docente; solo en una abierta ya corregida
 * @param aiAssisted      HU121: si la nota se asento aceptando una sugerencia aplicada por la IA
 * @param annulled        true si el profesor anulo esta pregunta, o todo el intento, por integridad
 * @param annulmentReason el motivo que cargo el profesor al anular; solo en la vista del profesor, y el alumno
 *                        no lo recibe (la clave no viaja)
 */
@Schema(description = "Una pregunta de la revision del intento propio")
public record AttemptReviewQuestion(
        @Schema(description = "Orden de la pregunta en el contenido, desde 1", example = "1") int position,
        @JsonProperty("item_version_id") Long itemVersionId,
        String statement,
        String type,
        @Schema(description = "False si el alumno dejo la pregunta sin responder") boolean answered,
        @Schema(implementation = Object.class, nullable = true,
                description = "Respuesta del alumno congelada al entregar, con la forma de su tipo; null si no respondio "
                        + "o si submitted_answers_visible es false (HU74)")
        @JsonProperty("student_response") JsonNode studentResponse,
        @Schema(description = "CORRECT, PARTIAL, INCORRECT, PENALIZED o PENDING (espera correccion de un profesor)")
        QuestionOutcome outcome,
        @Schema(types = {"number", "null"}, description = "Lo obtenido, sobre 100; null mientras no tiene puntaje "
                + "(PENDING) o si el intento se entrego sin respuestas", example = "50.00")
        @JsonProperty("points_obtained") BigDecimal pointsObtained,
        @Schema(description = "Lo que valia la pregunta, sobre 100", example = "50.00")
        @JsonProperty("points_possible") BigDecimal pointsPossible,
        @Schema(implementation = Object.class, nullable = true,
                description = "La clave de correccion del tipo (criterion). Solo viaja con answers_revealed; nunca "
                        + "para una abierta ni para un intento que espera correccion. En una calculada trae el "
                        + "sorteo del intento (values, options) y expected_value")
        @JsonProperty("correct_answer") JsonNode correctAnswer,
        @JsonProperty("grading_item_version_id") Long gradingItemVersionId,
        @Schema(implementation = Object.class, nullable = true,
                description = "Payload de la version usada para corregir. Solo viaja con answers_revealed")
        @JsonProperty("grading_payload") JsonNode gradingPayload,
        @Schema(implementation = Object.class, nullable = true,
                description = "Respuesta del alumno traducida a la version usada para corregir. Solo viaja con "
                        + "answers_revealed")
        @JsonProperty("grading_response") JsonNode gradingResponse,
        @Schema(nullable = true, description = "Solo CLOZE con la clave revelada: un elemento por hueco")
        List<AttemptReviewBlank> blanks,
        @Schema(nullable = true, description = "Devolucion del docente en una pregunta abierta ya corregida; null si "
                + "no hay o todavia espera correccion. Nunca es la justificacion de la IA sin confirmar")
        @JsonProperty("teacher_feedback") String teacherFeedback,
        @Schema(description = "True si la nota se asento aceptando una sugerencia de la IA (ai_outcome APPLIED), "
                + "confirmada por el docente. False en el resto")
        @JsonProperty("ai_assisted") boolean aiAssisted,
        @Schema(description = "True si el profesor anulo la pregunta, o el intento entero, por integridad. Su puntaje "
                + "queda en cero. Con la liberacion NEVER vale false")
        @JsonProperty("annulled") boolean annulled,
        @Schema(nullable = true, description = "Motivo que cargo el profesor al anular. Solo lo ve el profesor en "
                + "su vista del intento: la revision del alumno no trae esta clave")
        @JsonProperty("annulment_reason") @JsonInclude(JsonInclude.Include.NON_NULL) String annulmentReason) {
}
