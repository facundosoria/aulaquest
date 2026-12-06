package ar.edu.utn.frc.tup.p4.dtos.hu16;

import ar.edu.utn.frc.tup.p4.models.EvaluationStatus;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.UUID;

/**
 * Response body for {@code POST /evaluations} (HU16).
 *
 * <p>Returned with HTTP 202 Accepted regardless of whether a draft existed.
 * The grade is intentionally absent: the endpoint must never reveal it
 * (HU16 acceptance criteria).</p>
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ClosureAcknowledgementResponse {

    /** Identifier of the evaluation record created or found (idempotent). */
    @JsonProperty("evaluation_id")
    private UUID evaluationId;

    /**
     * Acuse de cierre del contrato CI-40: FINAL con respuestas, NO_ANSWERS sin respuestas.
     * PENDING queda interno y se traduce a FINAL; este acuse no afirma que ya exista nota.
     */
    @Schema(description = "CI-40: acuse de cierre, no disponibilidad de nota. PENDING permanece interno.",
            allowableValues = {EvaluationStatus.FINAL, EvaluationStatus.NO_ANSWERS})
    private String status;

    /**
     * Correction routing indicator (CI-73).
     * Possible values: {@code IMMEDIATE}, {@code DEFERRED}.
     */
    private String correction;

}
