package ar.edu.utn.frc.tup.p4.community.cohorts.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Size;

/**
 * Optional request payload when reprovisioning a cohort community.
 *
 * @param reason optional reason for reprovisioning audit
 */
@Schema(description = "Peticion opcional para reprovisionar una comunidad de cohorte")
@SuppressWarnings("PMD.CommentSize")
public record AdminReprovisionRequest(
        @JsonProperty("reason")
        @Size(max = MAX_REASON_LENGTH, message = "reason must be at most 500 characters")
        @Schema(description = "Motivo del reprovisionamiento para auditoria",
                example = "Sincronizacion de datos con courses")
        String reason
) {

    /** Maximum allowed characters for reprovision reason. */
    public static final int MAX_REASON_LENGTH = 500;
}
