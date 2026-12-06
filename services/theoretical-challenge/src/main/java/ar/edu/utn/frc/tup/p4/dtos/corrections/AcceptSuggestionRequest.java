package ar.edu.utn.frc.tup.p4.dtos.corrections;

import ar.edu.utn.frc.tup.p4.models.CorrectionReasonLimits;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import org.hibernate.validator.constraints.CodePointLength;

/**
 * HU121 - Lo que el profesor puede mandar al aceptar la sugerencia del Tema 07. El cuerpo es opcional.
 *
 * @param teacherFeedback la devolucion que ve el alumno; si no viene, el alumno no ve devolucion
 */
@Schema(description = "Devolucion opcional al aceptar la sugerencia de correccion")
public record AcceptSuggestionRequest(

        @Schema(description = "Devolucion que ve el alumno, hasta 2000 puntos de codigo Unicode. Si no viene, el alumno "
                + "no ve devolucion: la justificacion de la IA nunca se le muestra", nullable = true,
                example = "Bien planteado; revisa la definicion de herencia",
                maxLength = CorrectionReasonLimits.MANUAL_MAX_CODE_POINTS)
        @CodePointLength(max = CorrectionReasonLimits.MANUAL_MAX_CODE_POINTS,
                message = "correction.teacher_feedback.too_long")
        @JsonProperty("teacher_feedback")
        String teacherFeedback) {
}
