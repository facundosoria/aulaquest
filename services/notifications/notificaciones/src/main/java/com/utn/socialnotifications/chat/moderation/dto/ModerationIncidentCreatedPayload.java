package com.utn.socialnotifications.chat.moderation.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.UUID;

/**
 * Payload of the MODERATION_INCIDENT_CREATED Kafka event emitted by chat-service.
 *
 * <p>Sent to {@code chat.events} with {@code message_id} as key when a high severity
 * moderation incident is created.
 *
 * @param incidentId moderation incident identifier.
 * @param messageId chat message identifier.
 * @param channelId chat channel identifier.
 * @param courseId course identifier, or null if staff 1:1.
 * @param senderId author identifier.
 * @param severity assigned severity level (LOW, MEDIUM, HIGH).
 * @param category detected category.
 * @param decisionId opaque decision identifier received from the LLM, or null.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
@SuppressWarnings("PMD.CommentSize")
public record ModerationIncidentCreatedPayload(
        @JsonProperty("incident_id") UUID incidentId,
        @JsonProperty("message_id") UUID messageId,
        @JsonProperty("channel_id") UUID channelId,
        @JsonProperty("course_id") UUID courseId,
        @JsonProperty("sender_id") UUID senderId,
        @JsonProperty("severity") String severity,
        @JsonProperty("category") String category,
        @JsonProperty("decision_id") UUID decisionId
) {
}
