package com.utn.socialnotifications.chat.read;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.util.UUID;

/**
 * Last read instant of one member.
 *
 * @param userId member.
 * @param lastReadAt last read instant, or null when the member has not read anything yet.
 */
@SuppressWarnings("PMD.CommentSize")
public record MemberReadStateResponse(
        @JsonProperty("user_id") UUID userId,
        @JsonProperty("last_read_at") Instant lastReadAt) {
}
