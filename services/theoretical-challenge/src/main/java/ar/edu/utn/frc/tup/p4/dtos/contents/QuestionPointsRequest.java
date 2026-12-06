package ar.edu.utn.frc.tup.p4.dtos.contents;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;

/**
 * El puntaje nuevo de una pregunta de un contenido ya compuesto (HU49).
 *
 * <p>La pregunta se nombra por la version que tiene el contenido, la que devuelve
 * su vista de profesor: desde HU50 es la de la copia, no la del banco que se mando
 * al componer. Dentro de un contenido cada version aparece una sola vez
 * ({@code uq_content_item_version}). Las reglas del puntaje son las mismas que en
 * {@link ContentItemRequest}.</p>
 *
 * @param itemVersionId la version de la pregunta dentro del contenido
 * @param points        cuanto pasa a valer, mayor a 0 y con hasta 2 decimales
 */
@Schema(description = "El puntaje nuevo de una pregunta del contenido")
public record QuestionPointsRequest(

        @Schema(description = "Version de la pregunta dentro del contenido, la de su vista de profesor. "
                + "Desde HU50 es la version de la copia, no la del banco", example = "7")
        @JsonProperty("item_version_id")
        @NotNull(message = "falta el item_version_id")
        Long itemVersionId,

        @Schema(description = "Puntaje nuevo de la pregunta, mayor a 0, con hasta 2 decimales. Siempre sobre 100",
                example = "33.33")
        @JsonProperty("points")
        @NotNull(message = "falta el puntaje")
        @Positive(message = "el puntaje tiene que ser mayor a 0")
        @Digits(integer = POINTS_INTEGER_DIGITS, fraction = POINTS_DECIMALS,
                message = "el puntaje admite hasta 2 decimales")
        BigDecimal points) {

    /** Tres digitos enteros: el maximo que un puntaje puede valer es 100. */
    private static final int POINTS_INTEGER_DIGITS = 3;

    /** Los 2 decimales que pide CI-69. */
    private static final int POINTS_DECIMALS = 2;
}
