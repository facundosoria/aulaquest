package ar.edu.utn.frc.tup.p4.dtos.contents;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.UUID;

/**
 * El cuestionario vigente de un desafio tal como se guardo, para volver a abrirlo en el compositor.
 *
 * <p>Los intentos no impiden editarlo: la edicion crea una version nueva para los intentos que se abran
 * despues, y los abiertos y entregados siguen con la suya. Los conteos son para avisarle al profesor.</p>
 *
 * @param challengeId      el desafio del motor al que pertenece
 * @param content          la vista del profesor, con preguntas, claves y configuracion
 * @param openAttempts     los intentos que un alumno todavia esta respondiendo, en cualquier version
 * @param submittedAttempts las entregas, en cualquier version
 * @param courseCohortId   el curso del cuestionario, o {@code null} si no es de un curso
 */
@Schema(description = "El cuestionario vigente de un desafio y cuantos intentos tiene, que siguen con su version "
        + "si se edita")
public record EditableContentResponse(
        @JsonProperty("challenge_id") UUID challengeId,
        TeacherContentResponse content,
        @Schema(description = "Intentos abiertos: los terminan con la version que abrieron", example = "2")
        @JsonProperty("open_attempts") long openAttempts,
        @Schema(description = "Entregas: conservan la version y la nota que tuvieron", example = "5")
        @JsonProperty("submitted_attempts") long submittedAttempts,
        @Schema(description = "Curso del cuestionario, para que el front decida permisos por su membresia; "
                + "null si no es de un curso", nullable = true)
        @JsonProperty("course_cohort_id") UUID courseCohortId) {
}
