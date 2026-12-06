package com.utn.socialnotifications.chat.retention.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Request payload to request batch anonymization (HU 5/5 - T03, BR-01).
 *
 * @param confirmation explicit confirmation matching batchId to prevent accidental requests.
 * @param reason mandatory justification for anonymization.
 */
@SuppressWarnings("PMD.CommentSize")
public record AnonymizeRetentionBatchRequest(
        @JsonProperty("confirmation")
        @NotBlank(message = "Confirmation is required and must match batchId")
        String confirmation,

        @JsonProperty("reason")
        @NotBlank(message = "Reason is required")
        @Size(max = MAX_REASON_LENGTH, message = "Reason cannot exceed 1000 characters")
        String reason
) {

    /** Maximum allowed characters for anonymization justification reason. */
    public static final int MAX_REASON_LENGTH = 1000;

    /**
     * Sanitizes and extracts trimmed reason.
     *
     * @return trimmed reason or null.
     */
    public String effectiveReason() {
        return reason != null ? reason.trim() : null;
    }

    /**
     * Sanitizes and extracts trimmed confirmation.
     *
     * @return trimmed confirmation or null.
     */
    public String effectiveConfirmation() {
        return confirmation != null ? confirmation.trim() : null;
    }
}
