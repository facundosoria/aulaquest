package com.utn.socialnotifications.chat.incident.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.util.UUID;

/**
 * Event payload notifying teachers and admins of a message report (HU 5/3 - T03).
 *
 * @param incidentId unique incident identifier.
 * @param messageId reported message identifier.
 * @param channelId chat channel identifier.
 * @param courseId course identifier.
 * @param reason reported reason from closed catalog.
 * @param reportedAt timestamp of the report.
 * @param severity evaluated severity level, or null if pending.
 * @param category evaluated category name, or null if unassigned.
 */
@SuppressWarnings("PMD.CommentSize")
public record ChatMessageReportedPayload(
        @JsonProperty("incidentId") UUID incidentId,
        @JsonProperty("messageId") UUID messageId,
        @JsonProperty("channelId") UUID channelId,
        @JsonProperty("courseId") UUID courseId,
        @JsonProperty("reason") String reason,
        @JsonProperty("reportedAt") Instant reportedAt,
        @JsonProperty("severity") String severity,
        @JsonProperty("category") String category) {

    /**
     * Backward-compatible constructor without severity and category.
     *
     * @param initialIncidentId unique incident identifier.
     * @param initialMessageId reported message identifier.
     * @param initialChannelId chat channel identifier.
     * @param initialCourseId course identifier.
     * @param initialReason reported reason from closed catalog.
     * @param initialReportedAt timestamp of the report.
     */
    public ChatMessageReportedPayload(
            final UUID initialIncidentId,
            final UUID initialMessageId,
            final UUID initialChannelId,
            final UUID initialCourseId,
            final String initialReason,
            final Instant initialReportedAt) {
        this(initialIncidentId, initialMessageId, initialChannelId, initialCourseId, initialReason, initialReportedAt, null, null);
    }
}
