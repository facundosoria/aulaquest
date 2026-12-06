package ar.edu.utn.frc.tup.p4.dtos.contents;

import ar.edu.utn.frc.tup.p4.models.DistributionMode;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

/**
 * Bolsa de preguntas: una regla de sorteo del contenido que se esta componiendo.
 *
 * <p>Las preguntas de la regla son las de {@code items} que la nombran en {@code draw_rule}; cada intento
 * recibe {@code draw_count} de ellas, distintas, al azar.</p>
 *
 * @param rule             el numero de la regla, que nombran las preguntas
 * @param drawCount        cuantas preguntas de la regla recibe cada intento
 * @param distributionMode reparto equitativo: al azar o las menos recibidas; {@code null} es al azar
 */
@Schema(description = "Bolsa de preguntas: una regla de sorteo. Cada intento recibe draw_count preguntas distintas "
        + "de las de items que la nombran en draw_rule, al azar o las menos recibidas segun distribution_mode")
public record DrawRuleRequest(

        @Schema(description = "Numero de la regla, desde 1. No se puede repetir", example = "1")
        @JsonProperty("rule")
        @NotNull(message = "falta el numero de la regla")
        @Positive(message = "la regla tiene que ser mayor a 0")
        Integer rule,

        @Schema(description = "Cuantas preguntas de la regla recibe cada intento. No puede superar las preguntas "
                + "de la regla", example = "3")
        @JsonProperty("draw_count")
        @NotNull(message = "falta draw_count")
        @Positive(message = "draw_count tiene que ser mayor a 0")
        Integer drawCount,

        @Schema(description = "Reparto equitativo. RANDOM sortea al azar; BALANCED da a cada entrada al desafio las "
                + "preguntas menos recibidas, asi la diferencia entre la mas y la menos recibida no pasa de 1. "
                + "Si no viene, RANDOM", example = "BALANCED", nullable = true)
        @JsonProperty("distribution_mode")
        DistributionMode distributionMode) {

    /**
     * Una regla al azar, la forma anterior al reparto equitativo.
     *
     * @param number el numero de la regla
     * @param count  cuantas preguntas sortea
     */
    public DrawRuleRequest(final Integer number, final Integer count) {
        this(number, count, null);
    }

    /**
     * El modo que vale: el pedido, o al azar si no vino.
     *
     * @return el modo de reparto
     */
    public DistributionMode distributionModeOrDefault() {
        return DistributionMode.orDefault(distributionMode);
    }
}
