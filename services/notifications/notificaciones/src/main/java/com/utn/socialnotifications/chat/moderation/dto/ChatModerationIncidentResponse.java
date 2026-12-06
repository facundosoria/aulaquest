package com.utn.socialnotifications.chat.moderation.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.utn.socialnotifications.chat.moderation.model.ChatModerationIncident;
import com.utn.socialnotifications.chat.moderation.model.IncidentStatus;
import com.utn.socialnotifications.chat.moderation.model.ModerationSeverity;
import java.time.Instant;
import java.util.UUID;

/**
 * DTO representing a moderation incident in API responses for docentes and admins.
 *
 * @param incidentId unique incident identifier.
 * @param messageId associated chat message identifier.
 * @param status lifecycle status of the incident.
 * @param severity evaluated severity level.
 * @param category detected category.
 * @param retentionHold whether retention hold is active.
 * @param createdAt creation timestamp in UTC.
 * @param updatedAt last update timestamp in UTC.
 */
@SuppressWarnings("PMD.CommentSize")
public record ChatModerationIncidentResponse(
        @JsonProperty("incident_id") UUID incidentId,
        @JsonProperty("message_id") UUID messageId,
        @JsonProperty("status") IncidentStatus status,
        @JsonProperty("severity") ModerationSeverity severity,
        @JsonProperty("category") String category,
        @JsonProperty("retention_hold") boolean retentionHold,
        @JsonProperty("created_at") Instant createdAt,
        @JsonProperty("updated_at") Instant updatedAt
) {

    /**
     * Converts a JPA entity to a response DTO.
     *
     * @param entity incident entity.
     * @return response DTO.
     */
    public static ChatModerationIncidentResponse fromEntity(
            final ChatModerationIncident entity) {
        return new ChatModerationIncidentResponse(
                entity.getIncidentId(),
                entity.getMessageId(),
                entity.getStatus(),
                entity.getSeverity(),
                entity.getCategory(),
                entity.isRetentionHold(),
                entity.getCreatedAt(),
                entity.getUpdatedAt()
        );
    }
}
