package com.utn.socialnotifications.chat.request;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * A request in the recipient's inbox or spam: "{requester_name} quiere enviarte un mensaje".
 *
 * @param requestId request identifier, to accept or decline it.
 * @param channelId DIRECT room it opens.
 * @param requesterId person who wrote.
 * @param requesterName their full name, or {@code null} when the directory does not have it yet.
 * @param requesterRole {@code STUDENT} or {@code PROFESSOR}, or {@code null} when unknown.
 * @param preview their first message.
 * @param requestedAt when it was sent.
 * @param folder {@code INBOX} or {@code SPAM}.
 * @param sharedCourses courses the pair currently share; empty when none.
 */
@SuppressWarnings("PMD.CommentSize")
public record ReceivedRequestResponse(
        @JsonProperty("request_id") UUID requestId,
        @JsonProperty("channel_id") UUID channelId,
        @JsonProperty("requester_id") UUID requesterId,
        @JsonProperty("requester_name") String requesterName,
        @JsonProperty("requester_role") String requesterRole,
        @JsonProperty("preview") String preview,
        @JsonProperty("requested_at") Instant requestedAt,
        @JsonProperty("folder") MessageRequestFolder folder,
        @JsonProperty("shared_courses") List<SharedCourseResponse> sharedCourses) {
}
