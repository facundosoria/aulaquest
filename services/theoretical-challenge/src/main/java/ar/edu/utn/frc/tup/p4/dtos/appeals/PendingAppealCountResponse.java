package ar.edu.utn.frc.tup.p4.dtos.appeals;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * HU122 - Cuantas apelaciones esperan al docente, para el contador del menu.
 *
 * @param pending la cantidad
 */
@Schema(description = "Apelaciones pendientes del docente")
public record PendingAppealCountResponse(
        @Schema(description = "Cantidad de apelaciones pendientes", example = "3") long pending) {
}
