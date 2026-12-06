package com.utn.socialnotifications.chat.moderation.history.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.utn.socialnotifications.chat.incident.model.ChatIncidentReason;
import com.utn.socialnotifications.chat.incident.model.ChatIncidentStatus;
import com.utn.socialnotifications.chat.moderation.history.ModerationHistoryEntry;
import com.utn.socialnotifications.chat.moderation.model.ModerationSeverity;
import java.time.Instant;
import java.util.UUID;

/**
 * One record of the moderation history as the backoffice reads it (HU 3/20 - T02).
 *
 * <p>Wire names are snake_case. The service already sets
 * {@code spring.jackson.property-naming-strategy=SNAKE_CASE}, so the annotations are documentation
 * and a safeguard: they keep every wire name greppable and survive a change to that setting.</p>
 *
 * <p>There is no field for the blocked text. The read model does not carry it, and a list is the
 * wrong place to hand out a message a story calls sensitive.</p>
 *
 * @param incidentId incident identifier.
 * @param courseId course the incident belongs to.
 * @param channelId chat the moderated message was written in.
 * @param messageId message that originated the incident.
 * @param authorId author of the moderated message.
 * @param incidentType what opened the incident: a user report or a moderation block.
 * @param incidentStatus lifecycle status of the incident.
 * @param severity severity the filter evaluated, null when it recorded none.
 * @param category category the moderation filter reported, null when there is no filter verdict.
 * @param occurredAt moment the incident was opened, which is what the date range filters on.
 */
@SuppressWarnings("PMD.CommentSize")
public record ModerationHistoryResponse(
        @JsonProperty("incident_id") UUID incidentId,
        @JsonProperty("course_id") UUID courseId,
        @JsonProperty("channel_id") UUID channelId,
        @JsonProperty("message_id") UUID messageId,
        @JsonProperty("author_id") UUID authorId,
        @JsonProperty("incident_type") ChatIncidentReason incidentType,
        @JsonProperty("incident_status") ChatIncidentStatus incidentStatus,
        @JsonProperty("severity") ModerationSeverity severity,
        @JsonProperty("category") String category,
        @JsonProperty("occurred_at") Instant occurredAt) {

    /**
     * Converts a read model row into its wire representation.
     *
     * @param entry row of the unified history.
     * @return the response record.
     */
    public static ModerationHistoryResponse fromEntry(final ModerationHistoryEntry entry) {
        return new ModerationHistoryResponse(
                entry.incidentId(),
                entry.courseId(),
                entry.channelId(),
                entry.messageId(),
                entry.authorId(),
                entry.incidentType(),
                entry.incidentStatus(),
                entry.severity(),
                entry.category(),
                entry.occurredAt());
    }
}
