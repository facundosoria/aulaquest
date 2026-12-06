package ar.edu.utn.frc.tup.p4.dtos.item;

import ar.edu.utn.frc.tup.p4.dtos.contents.QuestionEdit;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.util.List;

/**
 * D23 - Las ediciones de un mismo guardado del cuestionario, para simularlas juntas.
 *
 * @param questionEdits las preguntas guardadas que cambiaron, con el mismo cuerpo que el guardado
 * @param passThreshold el umbral de aprobado sobre 100 que informa el Motor, o {@code null} si no se conoce
 */
// PMD no ve las constantes que se usan solo dentro de las anotaciones de los componentes del record.
@SuppressWarnings("PMD.UnusedPrivateField")
public record ItemsGradePreviewRequest(
        @JsonProperty("question_edits")
        @NotEmpty(message = "faltan las preguntas editadas")
        @Schema(description = "Las preguntas guardadas que cambiaron en el mismo guardado; se simulan juntas")
        List<@NotNull @Valid QuestionEdit> questionEdits,
        @JsonProperty("pass_threshold")
        @DecimalMin("0.00") @DecimalMax("100.00")
        @Digits(integer = MAX_INTEGER_DIGITS, fraction = MAX_FRACTION_DIGITS, message = "pass_threshold admite hasta 2 decimales")
        @Schema(description = "Umbral de aprobado sobre 100 que informa el Motor; ausente si no se conoce")
        BigDecimal passThreshold) {

    /** Cantidad de digitos enteros del umbral sobre 100. */
    private static final int MAX_INTEGER_DIGITS = 3;

    /** Precision decimal de las notas. */
    private static final int MAX_FRACTION_DIGITS = 2;
}
