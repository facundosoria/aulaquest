package ar.edu.utn.frc.tup.p4.dtos.appeals;

import ar.edu.utn.frc.tup.p4.models.AppealLimits;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.hibernate.validator.constraints.CodePointLength;

import java.math.BigDecimal;

/**
 * HU122 - El docente resuelve una apelacion. El tope del puntaje es lo que vale la pregunta, que solo
 * conoce el servicio: un puntaje mayor da 400 ahi.
 *
 * @param decision        mantener o modificar
 * @param points          el puntaje nuevo, sobre 100; obligatorio solo al modificar
 * @param teacherResponse la respuesta del docente, obligatoria; al modificar es el motivo de la recorreccion. El
 *                        minimo de 5 caracteres lo mide el servicio sin los espacios de los bordes, que es lo que
 *                        se guarda
 */
@Schema(description = "Resolucion de una apelacion")
public record ResolveAppealRequest(
        @Schema(description = "UPHELD mantiene la nota; MODIFIED la cambia", example = "MODIFIED")
        @NotNull(message = "appeal.decision.required")
        @JsonProperty("decision")
        AppealDecision decision,

        @Schema(description = "Puntaje nuevo sobre 100 con hasta 2 decimales; obligatorio con MODIFIED y ausente con "
                + "UPHELD", nullable = true, example = "20.00")
        @DecimalMin(value = "0", message = "appeal.points.negative")
        @Digits(integer = POINTS_INTEGER_DIGITS, fraction = POINTS_DECIMALS, message = "appeal.points.decimals")
        @JsonProperty("points")
        BigDecimal points,

        @Schema(description = "Respuesta al alumno, de 5 a 2000 puntos de codigo Unicode. Al modificar queda como motivo "
                + "de la recorreccion (HU34)", example = "Revise la respuesta: el segundo concepto esta bien explicado",
                minLength = AppealLimits.RESPONSE_MIN_LENGTH, maxLength = AppealLimits.RESPONSE_MAX_CODE_POINTS)
        @NotBlank(message = "appeal.teacher_response.required")
        @CodePointLength(max = AppealLimits.RESPONSE_MAX_CODE_POINTS, message = "appeal.teacher_response.too_long")
        @JsonProperty("teacher_response")
        String teacherResponse) {

    /** Tres digitos enteros: un puntaje vale como maximo 100. */
    private static final int POINTS_INTEGER_DIGITS = 3;

    /** Los 2 decimales de CI-69. */
    private static final int POINTS_DECIMALS = 2;
}
