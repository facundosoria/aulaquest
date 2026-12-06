package ar.edu.utn.frc.tup.p4.dtos.attempts;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;

/**
 * HU74 (tarea #8195) - El resultado de un hueco de una pregunta CLOZE en la revision del intento.
 *
 * @param index          la posicion del hueco en el enunciado, desde 0 (la misma que {@code blanks[].index} de la respuesta)
 * @param correct        si el hueco obtuvo todo lo que valia
 * @param points         lo obtenido en el hueco, sobre 100 como el puntaje de la pregunta
 * @param pointsPossible lo que valia el hueco, sobre 100
 */
@Schema(description = "Resultado de un hueco de una pregunta CLOZE")
public record AttemptReviewBlank(@Schema(description = "Posicion del hueco, desde 0", example = "0") int index,
                                 @Schema(description = "Si el hueco obtuvo todo lo que valia", example = "true")
                                 boolean correct,
                                 @Schema(description = "Lo obtenido en el hueco, en la misma escala que el puntaje de "
                                         + "la pregunta (sobre 100)", example = "12.50")
                                 BigDecimal points,
                                 @Schema(description = "Lo que valia el hueco, en la misma escala (sobre 100)",
                                         example = "12.50")
                                 @JsonProperty("points_possible") BigDecimal pointsPossible) {
}
