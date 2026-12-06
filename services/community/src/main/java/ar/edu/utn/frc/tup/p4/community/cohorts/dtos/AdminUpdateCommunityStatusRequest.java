package ar.edu.utn.frc.tup.p4.community.cohorts.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Request payload to update the status of a cohort community (archive/reactivate).
 *
 * @param status new status: ACTIVE or READ_ONLY
 * @param reason justification for moderation audit
 */
@Schema(description = "Peticion administrativa para actualizar el estado de una comunidad")
@SuppressWarnings("PMD.CommentSize")
public record AdminUpdateCommunityStatusRequest(
        @JsonProperty("status")
        @NotNull(message = "status is required")
        @Pattern(regexp = "^(ACTIVE|READ_ONLY)$", message = "status must be either ACTIVE or READ_ONLY")
        @Schema(description = "Nuevo estado de la comunidad", allowableValues = {"ACTIVE", "READ_ONLY"},
                example = "READ_ONLY")
        String status,

        @JsonProperty("reason")
        @NotBlank(message = "reason is required")
        @Size(min = MIN_REASON_LENGTH, max = MAX_REASON_LENGTH, message = "reason must be between 3 and 500 characters")
        @Schema(description = "Motivo de la accion administrativa para auditoria", example = "Cierre del ciclo lectivo")
        String reason
) {

    /** Minimum allowed characters for status update justification. */
    public static final int MIN_REASON_LENGTH = 3;

    /** Maximum allowed characters for status update justification. */
    public static final int MAX_REASON_LENGTH = 500;
}
