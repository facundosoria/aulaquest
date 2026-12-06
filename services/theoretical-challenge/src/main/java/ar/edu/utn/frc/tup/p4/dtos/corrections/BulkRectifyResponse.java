package ar.edu.utn.frc.tup.p4.dtos.corrections;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

/**
 * Respuesta consolidada de la rectificacion masiva.
 *
 * @param total cantidad total de respuestas procesadas sin duplicados
 * @param updated cantidad de respuestas cuya nota fue modificada
 * @param unchanged cantidad de respuestas que ya tenian la misma nota
 * @param failed cantidad de respuestas que no pudieron rectificarse
 * @param results detalle de cada respuesta ordenado por correction_id
 */
@Schema(description = "Respuesta consolidada de la rectificacion masiva")
public record BulkRectifyResponse(
        @Schema(description = "Cantidad total de respuestas procesadas", example = "3")
        @JsonProperty("total")
        int total,

        @Schema(description = "Cantidad de respuestas cuyo puntaje fue actualizado", example = "2")
        @JsonProperty("updated")
        int updated,

        @Schema(description = "Cantidad de respuestas cuyo puntaje no cambio", example = "1")
        @JsonProperty("unchanged")
        int unchanged,

        @Schema(description = "Cantidad de respuestas que fallaron", example = "0")
        @JsonProperty("failed")
        int failed,

        @Schema(description = "Detalle ordenado por correction_id")
        @JsonProperty("results")
        List<BulkRectifyItemResponse> results) {
}
