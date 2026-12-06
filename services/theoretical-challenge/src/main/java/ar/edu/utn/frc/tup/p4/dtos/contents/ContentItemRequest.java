package ar.edu.utn.frc.tup.p4.dtos.contents;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;

/**
 * Una pregunta dentro de un contenido que se esta componiendo (HU14).
 *
 * <p>Se referencia la <em>version</em> del item y no el item: es lo que hace que
 * una edicion posterior en el banco no cambie un contenido ya compuesto. Los
 * nombres del JSON son los del contrato publico y por eso van en castellano.</p>
 *
 * <p>El {@code item_version_id} es el mismo numero que devuelve el banco en
 * {@code ItemResponseDto} (HU10). Cuando se publico el contrato el banco todavia
 * no existia y aca decia UUID: quedaba lindo, pero nombraba algo que ninguna
 * respuesta del banco emite.</p>
 *
 * @param itemVersionId la version de la pregunta, del banco propio del profesor
 * @param order         la posicion en el contenido, desde 1
 * @param points        cuanto vale la pregunta, mayor a 0
 * @param drawRule      bolsa de preguntas: la regla de sorteo a la que pertenece; {@code null} si es fija
 */
@Schema(description = "Una pregunta del contenido, con su posicion y su puntaje")
public record ContentItemRequest(

        @Schema(description = "Version de la pregunta en el banco propio del profesor", example = "7")
        @JsonProperty("item_version_id")
        @NotNull(message = "falta el item_version_id")
        Long itemVersionId,

        @Schema(description = "Posicion en el contenido, desde 1. No se puede repetir", example = "1")
        @JsonProperty("order")
        @NotNull(message = "falta el orden")
        @Positive(message = "el orden tiene que ser mayor a 0")
        Integer order,

        @Schema(description = "Puntaje de la pregunta, mayor a 0, con hasta 2 decimales. Siempre sobre 100, "
                + "tambien con escala 10 (HU71): el front multiplica por 10 lo que carga el profesor",
                example = "33.33")
        @JsonProperty("points")
        @NotNull(message = "falta el puntaje")
        @Positive(message = "el puntaje tiene que ser mayor a 0")
        @Digits(integer = POINTS_INTEGER_DIGITS, fraction = POINTS_DECIMALS,
                message = "el puntaje admite hasta 2 decimales")
        BigDecimal points,

        @Schema(description = "Bolsa de preguntas: el numero de la regla de draw_rules a la que pertenece la "
                + "pregunta. Si viene, la pregunta solo la reciben los intentos a los que les toca en el sorteo y "
                + "points es lo que vale cuando sale. Sin draw_rule es una pregunta fija, que reciben todos",
                example = "1")
        @JsonProperty("draw_rule")
        @Positive(message = "la regla tiene que ser mayor a 0")
        Integer drawRule) {

    /** Tres digitos enteros: el maximo que un puntaje puede valer es 100. */
    private static final int POINTS_INTEGER_DIGITS = 3;

    /** Los 2 decimales que pide CI-69. */
    private static final int POINTS_DECIMALS = 2;

    /**
     * Una pregunta fija, que reciben todos los intentos.
     *
     * @param versionId     la version de la pregunta
     * @param position      la posicion en el contenido, desde 1
     * @param questionScore el puntaje
     */
    public ContentItemRequest(final Long versionId, final Integer position, final BigDecimal questionScore) {
        this(versionId, position, questionScore, null);
    }
}
