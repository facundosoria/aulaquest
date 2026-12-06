package ar.edu.utn.frc.tup.p4.dtos.integrity.resolution;

import ar.edu.utn.frc.tup.p4.models.IntegrityFlagStatus;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * HU116 - Lo que quedo despues de resolver la alerta.
 *
 * @param flagId        la alerta que se resolvio
 * @param status        el estado de esa alerta: {@code DISMISSED} o {@code CONFIRMED}
 * @param gradeBefore   la nota antes de la resolucion; {@code null} si el motor todavia no tenia nota
 * @param gradeAfter    la nota despues de la resolucion
 * @param resolvedFlags todas las alertas que cambiaron con esta decision
 */
@Schema(description = "Resultado de resolver una alerta de integridad")
public record IntegrityResolutionResponse(

        @Schema(description = "La alerta resuelta")
        @JsonProperty("flag_id")
        UUID flagId,

        @Schema(description = "Estado de la alerta resuelta", example = "CONFIRMED")
        @JsonProperty("status")
        IntegrityFlagStatus status,

        @Schema(description = "Nota antes de la resolucion, o null si el motor no tenia nota", example = "80.00")
        @JsonProperty("grade_before")
        BigDecimal gradeBefore,

        @Schema(description = "Nota despues de la resolucion", example = "60.00")
        @JsonProperty("grade_after")
        BigDecimal gradeAfter,

        @Schema(description = "Alertas que cambiaron de estado con esta decision")
        @JsonProperty("resolved_flags")
        List<UUID> resolvedFlags) {
}
