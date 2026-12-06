package ar.edu.utn.frc.tup.p4.dtos.corrections;

import ar.edu.utn.frc.tup.p4.dtos.common.StrictDecimalDeserializer;
import ar.edu.utn.frc.tup.p4.models.CorrectionReasonLimits;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotNull;
import org.hibernate.validator.constraints.CodePointLength;
import tools.jackson.databind.annotation.JsonDeserialize;

import java.math.BigDecimal;

/**
 * D-H - La nota total que el profesor fija para el intento, en la escala del cuestionario.
 *
 * <p>El tope superior depende de la escala del contenido (10 o 100), que solo conoce el servicio.
 * El motivo es opcional (D-J): si falta, la rectificacion usa un texto estandar.</p>
 *
 * @param grade  la nota total, de 0 al maximo de la escala, con hasta 2 decimales (CI-69)
 * @param reason el motivo del ajuste, opcional
 */
@Schema(description = "La nota total que el profesor fija para el intento")
public record AdjustTotalGradeRequest(

        @Schema(description = "Nota total en la escala del cuestionario (10 o 100), con hasta 2 decimales", example = "100")
        @NotNull(message = "grade es obligatorio")
        @DecimalMin(value = "0", message = "grade no puede ser negativo")
        // H-11: el rango y los decimales tienen mensajes separados. El entero no se acota con Digits (que daria
        // el mensaje de decimales para 1e999): lo acota @Max, y Digits mira solo la parte decimal.
        @Max(value = GRADE_MAX, message = "grade fuera de rango")
        @Digits(integer = Integer.MAX_VALUE, fraction = GRADE_DECIMALS, message = "grade admite hasta 2 decimales")
        @JsonProperty("grade")
        @JsonDeserialize(using = StrictDecimalDeserializer.class)
        BigDecimal grade,

        @Schema(description = "Motivo del ajuste, opcional, hasta 2000 puntos de codigo Unicode",
                example = "Reconocimiento por la participacion", maxLength = CorrectionReasonLimits.MANUAL_MAX_CODE_POINTS)
        @CodePointLength(max = CorrectionReasonLimits.MANUAL_MAX_CODE_POINTS, message = "correction.reason.too_long")
        @JsonProperty("reason")
        String reason) {

    /** La escala mas grande llega a 100: por encima, la nota esta fuera de rango. */
    private static final int GRADE_MAX = 100;

    /** Los 2 decimales que pide CI-69. */
    private static final int GRADE_DECIMALS = 2;
}
