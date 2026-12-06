package ar.edu.utn.frc.tup.p4.dtos.corrections;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;

/**
 * O-6: eleccion del profesor ante un recalculo de una nota total manual.
 * @param choice conservar la nota manual o volver a la calculada
 */
public record ResolveTotalGradeConflictRequest(
        @NotNull @Schema(description = "KEEP_MANUAL o USE_CALCULATED") Choice choice) {

    /** Opciones de resolucion del conflicto. */
    public enum Choice {
        /** Conserva la nota manual y aplica el nuevo detalle. */
        KEEP_MANUAL,
        /** Rectifica la nota manual hacia la calculada. */
        USE_CALCULATED
    }
}
