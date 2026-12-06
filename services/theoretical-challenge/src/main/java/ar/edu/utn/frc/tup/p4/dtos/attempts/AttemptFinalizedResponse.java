package ar.edu.utn.frc.tup.p4.dtos.attempts;

import com.fasterxml.jackson.annotation.JsonProperty;
import ar.edu.utn.frc.tup.p4.dtos.common.SchemaTypes;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.util.UUID;

/**
 * HU68 CA2 - Lectura de respaldo del motor, con los mismos nombres que el G05.
 *
 * @param attemptId          el intento
 * @param finalized          si ya se entrego
 * @param submissionDatetime cuando, en UTC; {@code null} si no se entrego
 * @param awaitingManualCorrection si la entrega espera la correccion de un profesor ({@code PENDING}): el
 *                                 motor no la trata como una correccion automatica colgada y espera su plazo
 */
@Schema(description = "Si el intento ya se entrego (respaldo del evento ATTEMPT_FINALIZED)")
public record AttemptFinalizedResponse(@JsonProperty("attempt_id") UUID attemptId, boolean finalized,
                                       @Schema(types = {SchemaTypes.STRING, SchemaTypes.NULL})
                                       @JsonProperty("submission_datetime") Instant submissionDatetime,
                                       @Schema(description = "La entrega espera la correccion de un profesor; "
                                               + "false si no se entrego o ya tiene nota")
                                       @JsonProperty("awaiting_manual_correction")
                                       boolean awaitingManualCorrection) {
}
