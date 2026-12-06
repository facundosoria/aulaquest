package ar.edu.utn.frc.tup.p4.dtos.corrections;

import ar.edu.utn.frc.tup.p4.models.ReanalysisStatus;
import ar.edu.utn.frc.tup.p4.models.ReanalysisUnavailableReason;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Re-analisis - Como esta el re-analisis de la sugerencia de una respuesta de la cola y si hoy se puede pedir otro.
 * Lo devuelve el pedido de re-analisis (202) y viaja en cada fila de la cola.
 *
 * @param status            el ultimo re-analisis ({@code NOT_APPLIED} si el Tema 07 no aplico IA), o {@code null}
 *                          si nunca se pidio
 * @param count             cuantos descontaron del tope (un {@code not_applied} no descuenta)
 * @param max               el tope configurado
 * @param available         si hoy se puede pedir uno nuevo
 * @param unavailableReason por que no, o {@code null} si se puede
 */
@Schema(description = "Estado del re-analisis de la sugerencia de la IA y si se puede pedir otro")
public record ReanalysisResponse(

        @Schema(description = "Ultimo re-analisis: REQUESTED en curso, COMPLETED si la sugerencia actual salio de el, "
                + "FAILED si fallo y se conserva la sugerencia anterior, NOT_APPLIED si el Tema 07 no aplico IA (curso "
                + "sin IA, camino apagado o respuesta sospechosa): no es una falla, se conserva la sugerencia anterior y "
                + "no descuenta del tope. Nulo si nunca se pidio", nullable = true,
                example = "REQUESTED")
        ReanalysisStatus status,

        @Schema(description = "Re-analisis ya pedidos que descuentan del tope. Uno que termino sin que el Tema 07 "
                + "aplicara IA (not_applied) no descuenta", example = "1")
        int count,

        @Schema(description = "Tope de re-analisis por respuesta", example = "3")
        int max,

        @Schema(description = "Si hoy se puede pedir un re-analisis nuevo; el front muestra el boton solo con true",
                example = "false")
        boolean available,

        @Schema(description = "Por que no se puede pedir, con available en false: GRADED, DEADLINE_PASSED, "
                + "HANDED_TO_AI, NO_SUGGESTION (sin sugerencia guardada), NO_AI_CORRECTION, NO_AI_RESULT (la "
                + "sugerencia vigente no paso por la IA: ai_outcome ausente o NOT_APPLIED), IN_PROGRESS o "
                + "LIMIT_REACHED. Nulo con available en true", nullable = true, example = "IN_PROGRESS")
        @JsonProperty("unavailable_reason")
        ReanalysisUnavailableReason unavailableReason) {
}
