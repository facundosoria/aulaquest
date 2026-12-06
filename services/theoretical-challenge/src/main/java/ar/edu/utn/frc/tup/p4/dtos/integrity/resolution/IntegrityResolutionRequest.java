package ar.edu.utn.frc.tup.p4.dtos.integrity.resolution;

import ar.edu.utn.frc.tup.p4.models.IntegrityResolutionAction;
import ar.edu.utn.frc.tup.p4.models.CorrectionReasonLimits;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Size;

/**
 * HU116 - La decision del profesor sobre una alerta de integridad.
 *
 * <p>El motivo es obligatorio para anular (entre 10 y 500 caracteres) y opcional para descartar.
 * El profesor sale del gateway: el request no lleva quien resuelve (HU56).</p>
 *
 * @param action la decision: {@code DISMISS}, {@code ANNUL_ITEM} o {@code ANNUL_ATTEMPT}
 * @param reason el motivo, obligatorio para anular
 */
@Schema(description = "Decision del profesor sobre una alerta de integridad")
public record IntegrityResolutionRequest(

        @Schema(description = "DISMISS descarta; ANNUL_ITEM anula la pregunta; ANNUL_ATTEMPT anula el intento",
                example = "ANNUL_ITEM")
        @JsonProperty("action")
        IntegrityResolutionAction action,

        @Schema(description = "Motivo de la decision: obligatorio para anular (10 a 500 caracteres)",
                example = "El alumno pego el enunciado completo desde otra ventana")
        @JsonProperty("reason")
        @Size(max = CorrectionReasonLimits.INTEGRITY_MAX_LENGTH, message = "integrity.reason.too_long")
        String reason) {
}
