package com.utn.socialnotifications.chat.incident.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.utn.socialnotifications.chat.incident.model.ReportReason;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Payload for reporting a chat message (HU 5/3 - T03).
 *
 * @param reason closed catalog reason for the report.
 * @param comment optional comment explaining the report (max 500 characters).
 */
public record ReportMessageRequest(
        @JsonProperty("reason")
        @NotNull(message = "Report reason is mandatory")
        ReportReason reason,

        @JsonProperty("comment")
        @Size(max = MAX_COMMENT_LENGTH, message = "Comment must not exceed 500 characters")
        String comment) {

    /** Maximum allowed character length for report comments. */
    public static final int MAX_COMMENT_LENGTH = 500;
}
