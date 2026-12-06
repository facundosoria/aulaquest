package com.utn.socialnotifications.chat.moderation.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.util.UUID;

/**
 * Payload of the MODERATION_DECISION_REVERSED Kafka event emitted by chat-service.
 *
 * <p>Sent to {@code chat.events} with {@code message_id} as key when a docente
 * or admin accepts an appeal or frees a blocked message.
 *
 * @param messageId chat message identifier.
 * @param decisionId decision identifier of the final BLOCK decision being reversed.
 * @param reversedAt reversal timestamp in UTC.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
@SuppressWarnings("PMD.CommentSize")
public record ModerationDecisionReversedPayload(
        @JsonProperty("message_id") UUID messageId,
        @JsonProperty("decision_id") UUID decisionId,
        @JsonProperty("reversed_at") Instant reversedAt
) {
}
