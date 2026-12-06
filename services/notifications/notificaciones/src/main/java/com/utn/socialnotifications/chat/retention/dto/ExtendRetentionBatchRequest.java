package com.utn.socialnotifications.chat.retention.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.Future;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;

/**
 * Request payload for extending an administrative retention batch (HU 5/5 - T02, RF-NFR-10).
 *
 * @param newRetentionUntil target future expiration instant.
 * @param reason justification for the retention extension (mandatory, non-empty, max 1000 characters).
 */
@SuppressWarnings("PMD.CommentSize")
public record ExtendRetentionBatchRequest(
        @JsonProperty("new_retention_until")
        @NotNull(message = "New retention date is required")
        @Future(message = "New retention date must be in the future")
        Instant newRetentionUntil,

        @JsonProperty("reason")
        @NotBlank(message = "Reason is required")
        @Size(max = MAX_REASON_LENGTH, message = "Reason cannot exceed 1000 characters")
        String reason
) {

    /** Maximum allowed length for extension reason. */
    public static final int MAX_REASON_LENGTH = 1000;

    /**
     * Sanitizes and extracts trimmed reason.
     *
     * @return trimmed reason or null.
     */
    public String effectiveReason() {
        return reason != null ? reason.trim() : null;
    }
}
