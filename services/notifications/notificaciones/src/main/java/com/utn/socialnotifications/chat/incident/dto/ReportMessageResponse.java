package com.utn.socialnotifications.chat.incident.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.utn.socialnotifications.chat.incident.model.ReportReason;
import java.time.Instant;
import java.util.UUID;

/**
 * Summary response returned upon reporting a chat message (HU 5/3 - T03).
 *
 * <p>BR-03: Reporter identity is omitted to protect reporting user anonymity.</p>
 *
 * @param incidentId unique incident identifier.
 * @param messageId reported message identifier.
 * @param status incident lifecycle status.
 * @param reason closed catalog reason.
 * @param reportedAt opening timestamp.
 */
@SuppressWarnings("PMD.CommentSize")
public record ReportMessageResponse(
        @JsonProperty("incidentId") UUID incidentId,
        @JsonProperty("messageId") UUID messageId,
        @JsonProperty("status") String status,
        @JsonProperty("reason") ReportReason reason,
        @JsonProperty("reportedAt") Instant reportedAt) {

    /**
     * Creates a response from a ChatIncident, preserving anonymity per BR-03.
     *
     * @param incident incident domain entity.
     * @return summary response without reporter identity.
     */
    public static ReportMessageResponse from(final com.utn.socialnotifications.chat.incident.model.ChatIncident incident) {
        return new ReportMessageResponse(
                incident.getId(),
                incident.getOriginMessageId(),
                incident.getStatus() != null ? incident.getStatus().name() : null,
                incident.getReportReason(),
                incident.getOpenedAt());
    }
}
