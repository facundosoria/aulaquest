package ar.edu.utn.frc.tup.p4.dtos.corrections;

import ar.edu.utn.frc.tup.p4.models.CorrectionReasonLimits;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import org.hibernate.validator.constraints.CodePointLength;

import java.math.BigDecimal;

/**
 * La nota que el profesor asienta sobre una respuesta abierta (HU36-CA2, HU34-CA1, CA2).
 *
 * <p>El tope superior es el puntaje de la pregunta en su contenido, que solo conoce el servicio:
 * una nota mayor da 400 ahi, no aca. No lleva al alumno ni al profesor: el profesor es el que trae
 * el gateway y la respuesta se identifica por la ruta (HU56).</p>
 *
 * <p>El motivo es opcional, tambien al modificar una nota ya asentada (D-J, antes HU34-CA2 lo exigia):
 * si falta, la rectificacion usa un texto estandar porque el motor exige uno no vacio.</p>
 *
 * @param points la nota, de 0 al puntaje de la pregunta, con hasta 2 decimales (CI-69)
 * @param reason motivo de la correccion o modificacion de nota (HU34)
 * @param teacherFeedback HU121: la devolucion que ve el alumno; si no viene se conserva la anterior
 */
@Schema(description = "La nota que el profesor asienta sobre una respuesta abierta")
public record SettleCorrectionRequest(

        @Schema(description = "Nota entre 0 y el puntaje de la pregunta, con hasta 2 decimales", example = "17.50")
        @NotNull(message = "points es obligatorio")
        @DecimalMin(value = "0", message = "points no puede ser negativo")
        @Digits(integer = POINTS_INTEGER_DIGITS, fraction = POINTS_DECIMALS, message = "points admite hasta 2 decimales")
        @JsonProperty("points")
        BigDecimal points,

        @Schema(description = "Motivo de la correccion o modificacion de nota, hasta 2000 puntos de codigo Unicode",
                example = "Se contemplo el desarrollo del punto 3", maxLength = CorrectionReasonLimits.MANUAL_MAX_CODE_POINTS)
        @CodePointLength(max = CorrectionReasonLimits.MANUAL_MAX_CODE_POINTS, message = "correction.reason.too_long")
        @JsonProperty("reason")
        String reason,

        @Schema(description = "Devolucion que ve el alumno en la revision del intento, hasta 2000 puntos de codigo "
                + "Unicode. Opcional: si no viene, se conserva la que ya tenia la respuesta", nullable = true,
                example = "Explicaste bien el concepto, pero falto un ejemplo",
                maxLength = CorrectionReasonLimits.MANUAL_MAX_CODE_POINTS)
        @CodePointLength(max = CorrectionReasonLimits.MANUAL_MAX_CODE_POINTS,
                message = "correction.teacher_feedback.too_long")
        @JsonProperty("teacher_feedback")
        String teacherFeedback) {

    /** Tres digitos enteros: el maximo que un puntaje puede valer es 100. */
    private static final int POINTS_INTEGER_DIGITS = 3;

    /** Los 2 decimales que pide CI-69. */
    private static final int POINTS_DECIMALS = 2;

    /**
     * Constructor de conveniencia para solicitudes con solo puntaje.
     *
     * @param score la nota asignada
     */
    public SettleCorrectionRequest(final BigDecimal score) {
        this(score, null, null);
    }

    /**
     * Constructor de conveniencia sin devolucion.
     *
     * @param score  la nota asignada
     * @param motive el motivo
     */
    public SettleCorrectionRequest(final BigDecimal score, final String motive) {
        this(score, motive, null);
    }
}
