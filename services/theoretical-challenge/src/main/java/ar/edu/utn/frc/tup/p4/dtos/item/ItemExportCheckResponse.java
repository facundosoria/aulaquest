package ar.edu.utn.frc.tup.p4.dtos.item;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

/**
 * Lo que saldria en una exportacion antes de descargarla: cuantas preguntas entran en el formato y cuales quedan
 * afuera, con el motivo. La descarga ({@code GET /items/export}) exporta exactamente las que entran.
 *
 * @param format          el formato pedido
 * @param exportableCount cuantas preguntas se exportan
 * @param omitted         las que el formato no puede escribir sin perder datos
 */
@Schema(description = "Las preguntas que entran en el formato y las que quedan afuera, antes de descargar")
public record ItemExportCheckResponse(
        @Schema(description = "Formato pedido", example = "csv") String format,
        @JsonProperty("exportable_count") @Schema(description = "Preguntas que se exportan", example = "18")
        int exportableCount,
        @ArraySchema(arraySchema = @Schema(description = "Preguntas que el formato no puede escribir; vacio si entran todas"))
        List<Omitted> omitted) {

    /**
     * Una pregunta que queda afuera.
     *
     * @param itemId    la pregunta
     * @param statement su enunciado, para que el profesor la reconozca
     * @param reason    por que el formato no puede escribirla
     */
    @Schema(description = "Una pregunta que el formato no puede escribir")
    public record Omitted(
            @JsonProperty("item_id") @Schema(description = "Pregunta del banco", example = "42") Long itemId,
            @Schema(description = "Enunciado de la pregunta") String statement,
            @Schema(description = "Motivo, en castellano", example = "tipo no admitido por este formato") String reason) {
    }
}
