package com.utn.socialnotifications.chat.request;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.UUID;

/**
 * What writing to a person, or accepting a request, left behind.
 *
 * @param requestId message request of the room.
 * @param channelId DIRECT room, where the conversation continues once accepted.
 * @param status {@code PENDING} while the recipient has not answered, {@code ACCEPTED} or {@code DECLINED} after.
 * @param messageId message just stored, or {@code null} when nothing was written.
 */
@SuppressWarnings("PMD.CommentSize")
public record MessageRequestOutcome(
        @JsonProperty("request_id") UUID requestId,
        @JsonProperty("channel_id") UUID channelId,
        @JsonProperty("status") MessageRequestStatus status,
        @JsonProperty("message_id") UUID messageId) {

    /**
     * Describes a request as it stands, the same status {@code GET /chat/requests/sent} shows.
     *
     * @param request the request.
     * @param messageId message just stored, or {@code null}.
     * @return the outcome.
     */
    static MessageRequestOutcome of(final MessageRequest request, final UUID messageId) {
        return new MessageRequestOutcome(request.getId(), request.getChannelId(), request.getStatus(), messageId);
    }
}
