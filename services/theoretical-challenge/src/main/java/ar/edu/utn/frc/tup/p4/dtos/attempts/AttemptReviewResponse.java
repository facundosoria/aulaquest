package ar.edu.utn.frc.tup.p4.dtos.attempts;

import ar.edu.utn.frc.tup.p4.models.AttemptResultStatus;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * HU74 (tarea #8195) - "Ver mis respuestas": las preguntas de un intento ya entregado con lo que contesto el
 * alumno, el puntaje por pregunta y, solo cuando la correccion termino, la clave.
 *
 * @param attemptId       el intento
 * @param status          el estado del intento, el mismo que {@code result} (nunca {@code OPEN} ni {@code DEADLINE_PASSED})
 * @param grade           la nota sobre 100; null salvo con el estado {@code GRADED}
 * @param gradeScale      la escala en la que se muestran la nota y los puntajes, 10 o 100 (HU71)
 * @param answersRevealed si las preguntas traen su clave ({@code correct_answer}, {@code blanks})
 * @param correctionVisible HU74: si se ve la correccion; false oculta puntajes, resultados, claves y devoluciones
 * @param submittedAnswersVisible HU74: false con la liberacion {@code NEVER} (solo la nota) o si el Motor no respondio;
 *                                entonces ninguna pregunta trae {@code student_response}
 * @param correctionRelease HU74: la liberacion del desafio segun el Motor, o null si no respondio o es la vista docente
 * @param questions       una entrada por pregunta, en el orden del contenido
 * @param manuallyAdjusted si la ultima rectificacion de la nota fue un ajuste total del profesor; sin motivo ni profesor
 * @param annulled         true si el profesor anulo el intento por integridad (ANNUL_ATTEMPT); sigue a
 *                         {@code submittedAnswersVisible}: con NEVER o sin respuesta del Motor, false
 */
@Schema(description = "Revision del intento propio ya entregado. Las claves viajan solo con answers_revealed")
public record AttemptReviewResponse(@JsonProperty("attempt_id") UUID attemptId,
                                    @Schema(description = "UNDER_REVIEW, GRADED, NO_ANSWERS o CORRECTION_EXPIRED, "
                                            + "como en result")
                                    AttemptResultStatus status,
                                    @Schema(types = {"number", "null"}, description = "Nota sobre 100; solo con GRADED",
                                            example = "87.55")
                                    BigDecimal grade,
                                    @Schema(description = "Escala de presentacion, 10 o 100 (HU71)", example = "10")
                                    @JsonProperty("grade_scale") int gradeScale,
                                    @Schema(description = "HU74: igual a correction_visible. True solo si el intento "
                                            + "esta corregido (GRADED) y el Motor dice que su correccion ya es "
                                            + "visible: recien ahi viajan correct_answer, grading_* y blanks")
                                    @JsonProperty("answers_revealed") boolean answersRevealed,
                                    @Schema(description = "HU74: false si la correccion no se libera: sin nota final, "
                                            + "con ON_PASS en un intento no aprobado, con AFTER_NODE_CLOSE antes del "
                                            + "cierre, con NEVER, o si el Motor no respondio. Ninguna pregunta trae "
                                            + "entonces outcome, puntajes, clave, grading_*, blanks ni devolucion; "
                                            + "student_response viaja segun submitted_answers_visible")
                                    @JsonProperty("correction_visible") boolean correctionVisible,
                                    @Schema(description = "HU74: false si el profesor eligio NEVER (solo la nota) o "
                                            + "si el Motor no respondio y no se sabe la liberacion; entonces ninguna "
                                            + "pregunta trae student_response. Con true y correction_visible false se "
                                            + "muestran las respuestas del alumno sin marcar correctas ni incorrectas")
                                    @JsonProperty("submitted_answers_visible") boolean submittedAnswersVisible,
                                    @Schema(types = {"string", "null"}, description = "HU74: la liberacion de la "
                                            + "correccion que eligio el profesor en el desafio: ON_PASS (solo el "
                                            + "intento aprobado), AFTER_NODE_CLOSE (al cerrar el nodo) o NEVER. "
                                            + "Null si el Motor no respondio algo usable", example = "ON_PASS")
                                    @JsonProperty("correction_release") String correctionRelease,
                                    List<AttemptReviewQuestion> questions,
                                    @Schema(description = "True si el profesor fijo la nota total a mano en la ultima "
                                            + "rectificacion. Sin motivo ni profesor: solo la marca")
                                    @JsonProperty("manually_adjusted") boolean manuallyAdjusted,
                                    @Schema(description = "True si el profesor anulo el intento entero por integridad. "
                                            + "Sigue a submitted_answers_visible: con NEVER o sin respuesta del Motor "
                                            + "vale false")
                                    @JsonProperty("annulled") boolean annulled) {
}
