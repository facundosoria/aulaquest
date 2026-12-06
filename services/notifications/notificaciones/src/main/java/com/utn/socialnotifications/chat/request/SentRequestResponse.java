package com.utn.socialnotifications.chat.request;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.util.UUID;

/**
 * A request the caller sent and nobody accepted: still waiting, or declined. The caller is told about
 * a decline through the bell, so the status is no secret.
 *
 * @param requestId request identifier.
 * @param channelId DIRECT room it opens.
 * @param recipientId person asked to accept.
 * @param recipientName their full name, or {@code null} when the directory does not have it yet.
 * @param preview the caller's first message.
 * @param requestedAt when it was sent.
 * @param status {@code PENDING} while the person has not answered, {@code DECLINED} once they refused.
 */
@SuppressWarnings("PMD.CommentSize")
public record SentRequestResponse(
        @JsonProperty("request_id") UUID requestId,
        @JsonProperty("channel_id") UUID channelId,
        @JsonProperty("recipient_id") UUID recipientId,
        @JsonProperty("recipient_name") String recipientName,
        @JsonProperty("preview") String preview,
        @JsonProperty("requested_at") Instant requestedAt,
        @JsonProperty("status") MessageRequestStatus status) {
}
