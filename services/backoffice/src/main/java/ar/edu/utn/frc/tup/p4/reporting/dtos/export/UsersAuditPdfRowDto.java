package ar.edu.utn.frc.tup.p4.reporting.dtos.export;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * One row of the users and access history as the audit screen shows it:
 * texts already worded and named by the front, never identifiers.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Schema(description = "Fila del historial de usuarios y accesos, tal como la muestra la pantalla")
public class UsersAuditPdfRowDto {

    /** Longest text a cell may hold. */
    private static final int MAX_CELL = 500;

    /** When the change happened, already formatted. */
    @JsonProperty("changed_at")
    @JsonAlias("changedAt")
    @Size(max = MAX_CELL)
    @Schema(description = "Fecha y hora del cambio", example = "17/11/26 12:25")
    private String changedAt;

    /** Who made the change. */
    @Size(max = MAX_CELL)
    @Schema(description = "Responsable", example = "Agustín Sánchez García")
    private String actor;

    /** What happened. */
    @Size(max = MAX_CELL)
    @Schema(description = "Tipo de evento", example = "Actualización de estado: Activo")
    private String action;

    /** Module or entity of the change. */
    @Size(max = MAX_CELL)
    @Schema(description = "Módulo o entidad", example = "Cuentas")
    private String kind;

    /** Account or record the change is about. */
    @Size(max = MAX_CELL)
    @Schema(description = "Cuenta afectada", example = "Agustín Sánchez García")
    private String subject;

    /** The changed fields, in words. */
    @Size(max = MAX_CELL)
    @Schema(description = "Cambios", example = "Estado: Pendiente de curso → Activo")
    private String changes;
}
