package com.utn.socialnotifications.chat.message;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Payload returned by llm-service for an agent mention.
 *
 * @param requestId invocation identifier.
 * @param source event source; only {@code CHAT} is accepted.
 * @param courseCohortId course of the channel.
 * @param contextType context kind, normally {@code COURSE_CHANNEL}.
 * @param contextId channel identifier.
 * @param messageId original mention identifier.
 * @param status resolution status.
 * @param replyText generated answer when the status is {@code ANSWERED} or {@code NO_SOURCE}.
 * @param citations RAG citations, possibly empty.
 * @param retryAfterSeconds suggested retry delay, or null.
 * @param resolvedAt resolution timestamp, or null.
 */
public record AgentMentionResolvedPayload(
        UUID requestId, String source, UUID courseCohortId, String contextType,
        String contextId, UUID messageId, String status, String replyText,
        List<AgentCitation> citations, Integer retryAfterSeconds, Instant resolvedAt) {

    /**
     * RAG source cited by the model.
     *
     * @param documentId source document identifier, or null.
     * @param documentName human-readable source document name.
     * @param pageNumber page number, or null.
     * @param chunkIndex chunk index, or null.
     * @param excerpt cited excerpt.
     */
    public record AgentCitation(UUID documentId, String documentName, Integer pageNumber,
                                Integer chunkIndex, String excerpt) {
    }
}
