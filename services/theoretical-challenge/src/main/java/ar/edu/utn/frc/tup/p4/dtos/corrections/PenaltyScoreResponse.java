package ar.edu.utn.frc.tup.p4.dtos.corrections;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;

/**
 * Penalizaciones (2026-11-12) - Cuanto desconto una penalizacion de la pregunta, como lo ve el profesor en la cola.
 * No es una nota: el {@code score} de la sugerencia ya es el neto y Teoricos no lo recalcula con este desglose.
 *
 * <p>Solo para el profesor: el nombre de la penalizacion es criterio del docente, y el fundamento de la IA nunca
 * llega al alumno ni a los logs.</p>
 *
 * @param key             la penalizacion, como la guarda la pregunta
 * @param name            su nombre visible
 * @param weight          el porcentaje de la pregunta que descuenta si no se cumple nada, sobre 100
 * @param breach          cuanto no se cumplio, de 0 (cumple) a 1 (no cumple nada)
 * @param deduction       lo que desconto, como fraccion de la pregunta: {@code weight / 100 x breach}
 * @param deductionPoints lo que desconto en puntos de la pregunta, con 2 decimales
 * @param justification   por que, segun la IA
 */
@Schema(description = "Penalizaciones: descuento de la IA por una regla no cumplida. No es una nota. Solo para el "
        + "profesor")
public record PenaltyScoreResponse(
        @Schema(description = "Clave de la penalizacion dentro de la pregunta", example = "sin_ejemplo")
        String key,
        @Schema(description = "Nombre visible de la penalizacion", example = "Sin ejemplo")
        String name,
        @Schema(description = "Porcentaje de la pregunta que descuenta si no se cumple nada, sobre 100", example = "30")
        BigDecimal weight,
        @Schema(description = "Cuanto no se cumplio, de 0 (cumple) a 1 (no cumple nada)", nullable = true,
                example = "0.5")
        Double breach,
        @Schema(description = "Lo que desconto, como fraccion de la pregunta (weight / 100 x breach)", nullable = true,
                example = "0.15")
        Double deduction,
        @Schema(description = "Lo que desconto en puntos de la pregunta, con 2 decimales", nullable = true,
                example = "1.50")
        @JsonProperty("deduction_points")
        BigDecimal deductionPoints,
        @Schema(description = "Fundamento de la IA para la penalizacion. Nunca llega al alumno; se muestra como texto",
                nullable = true)
        String justification) {

    /**
     * Sin el nombre ni el fundamento, que son texto del docente y de la IA.
     *
     * @return una representacion sin textos
     */
    @Override
    public String toString() {
        return "PenaltyScoreResponse[weight=" + weight + ", breach=" + breach + ", deduction=" + deduction
                + ", textos=omitidos]";
    }
}
