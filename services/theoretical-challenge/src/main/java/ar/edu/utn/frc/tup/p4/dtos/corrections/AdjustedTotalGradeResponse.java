package ar.edu.utn.frc.tup.p4.dtos.corrections;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * D-H - Lo que quedo despues de fijar la nota total de un intento.
 *
 * @param grade         la nota vigente, de 0 a 100 (la escala interna, igual que la que recibe el motor)
 * @param gradeRevision la revision vigente de la nota
 * @param auditId       el asiento de la rectificacion; {@code null} si la nota ya era esa y no hubo cambio
 * @param changed       si la nota cambio
 */
@Schema(description = "La nota total vigente despues del ajuste")
public record AdjustedTotalGradeResponse(

        @Schema(description = "Nota vigente de 0 a 100", example = "100.00")
        @JsonProperty("grade")
        BigDecimal grade,

        @Schema(description = "Revision vigente de la nota", example = "2")
        @JsonProperty("grade_revision")
        int gradeRevision,

        @Schema(description = "Asiento de la rectificacion; null si no hubo cambio", nullable = true)
        @JsonProperty("audit_id")
        UUID auditId,

        @Schema(description = "Si la nota cambio")
        @JsonProperty("changed")
        boolean changed) {
}
