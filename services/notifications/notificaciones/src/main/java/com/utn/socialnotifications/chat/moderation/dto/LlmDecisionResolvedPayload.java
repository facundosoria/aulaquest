package com.utn.socialnotifications.chat.moderation.dto;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.utn.socialnotifications.chat.moderation.model.LlmCategory;
import com.utn.socialnotifications.chat.moderation.model.LlmDecision;
import com.utn.socialnotifications.chat.moderation.model.LlmSeverity;
import java.time.Instant;
import java.util.UUID;

/**
 * Payload of the MODERATION_DECISION_RESOLVED Kafka event emitted by llm-service.
 *
 * @param messageId chat message identifier.
 * @param decision final verdict (ALLOW or BLOCK).
 * @param severity violation severity (LOW, MEDIUM, HIGH).
 * @param category content category (null with ALLOW).
 * @param decisionId opaque decision identifier.
 * @param resolvedAt resolution timestamp in UTC.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
@SuppressWarnings("PMD.CommentSize")
public record LlmDecisionResolvedPayload(
        @JsonProperty("message_id") @JsonAlias("messageId") UUID messageId,
        @JsonProperty("decision") LlmDecision decision,
        @JsonProperty("severity") LlmSeverity severity,
        @JsonProperty("category") LlmCategory category,
        @JsonProperty("decision_id") @JsonAlias("decisionId") UUID decisionId,
        @JsonProperty("resolved_at") @JsonAlias("resolvedAt") Instant resolvedAt
) {
}
