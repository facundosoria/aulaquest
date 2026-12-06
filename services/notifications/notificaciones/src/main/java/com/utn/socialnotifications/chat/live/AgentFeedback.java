package com.utn.socialnotifications.chat.live;

import java.util.UUID;

/**
 * Private lifecycle feedback for an asynchronous agent invocation.
 *
 * @param eventType feedback discriminator, such as {@code AGENT_PENDING} or {@code AGENT_UNAVAILABLE}.
 * @param requestId invocation identifier.
 * @param channelId channel of the original mention.
 * @param messageId original mention identifier.
 * @param reason failure reason, or null for pending.
 * @param retryAfterSeconds suggested retry delay, or null.
 */
public record AgentFeedback(String eventType, UUID requestId, UUID channelId, UUID messageId,
                            String reason, Integer retryAfterSeconds) {
}
