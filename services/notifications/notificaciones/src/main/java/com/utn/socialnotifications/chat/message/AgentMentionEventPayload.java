package com.utn.socialnotifications.chat.message;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Payload emitted when an allowed course message invokes the agent.
 *
 * @param requestId invocation identifier, reused as Kafka idempotency key.
 * @param courseCohortId course the channel belongs to.
 * @param contextType always {@code COURSE_CHANNEL}.
 * @param contextId channel identifier as string.
 * @param messageId mention message.
 * @param senderUserId who mentioned the agent.
 * @param senderRole {@code student} or {@code teacher}.
 * @param text mention text.
 * @param context previous messages wrapped as {@code recent_messages}.
 * @param mentionedAt when the mention was stored.
 */
public record AgentMentionEventPayload(
        UUID requestId,
        UUID courseCohortId,
        String contextType,
        String contextId,
        UUID messageId,
        UUID senderUserId,
        String senderRole,
        String text,
        Context context,
        Instant mentionedAt) {

    /**
     * Conversation slice sent to llm-service.
     *
     * @param recentMessages previous lines, oldest first.
     */
    public record Context(List<RecentAgentMessage> recentMessages) {
    }

    /**
     * A bounded message included as model context.
     *
     * @param role contract role.
     * @param text truncated content.
     */
    public record RecentAgentMessage(String role, String text) {
    }
}
