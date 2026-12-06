package ar.edu.utn.frc.tup.p4.dtos.corrections;

import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;

/**
 * D24 - El puntaje que la IA le dio a un criterio de la rubrica, como lo ve el profesor en la cola. No es una nota:
 * el {@code score} de la sugerencia ya es el total ponderado y Teoricos no lo recalcula con este desglose.
 *
 * <p>Solo para el profesor: el nombre y la descripcion del criterio son criterio del docente, y el fundamento de la
 * IA nunca llega al alumno ni a los logs.</p>
 *
 * @param key           el criterio, como lo guarda la pregunta
 * @param name          su nombre visible
 * @param weight        su peso en la rubrica, sobre 100
 * @param score         el puntaje del criterio, de 0 a 1
 * @param justification por que, segun la IA
 */
@Schema(description = "D24: puntaje de la IA para un criterio de la rubrica. No es una nota. Solo para el profesor")
public record CriterionScoreResponse(
        @Schema(description = "Clave del criterio dentro de la pregunta", example = "concepto")
        String key,
        @Schema(description = "Nombre visible del criterio", example = "Concepto")
        String name,
        @Schema(description = "Peso del criterio en la rubrica, sobre 100; acepta decimales", example = "60")
        BigDecimal weight,
        @Schema(description = "Puntaje de la IA para el criterio, de 0 a 1", nullable = true, example = "0.75")
        Double score,
        @Schema(description = "Fundamento de la IA para el criterio. Nunca llega al alumno; se muestra como texto",
                nullable = true)
        String justification) {

    /**
     * Sin el nombre ni el fundamento, que son texto del docente y de la IA.
     *
     * @return una representacion sin textos
     */
    @Override
    public String toString() {
        return "CriterionScoreResponse[weight=" + weight + ", score=" + score + ", textos=omitidos]";
    }
}
