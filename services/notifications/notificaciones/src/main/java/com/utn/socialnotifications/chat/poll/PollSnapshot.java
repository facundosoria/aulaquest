package com.utn.socialnotifications.chat.poll;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Channel-wide poll state. It deliberately excludes the caller-specific {@code my_option_ids} and
 * {@code can_close} fields of {@link ChatPollResponse}: the same snapshot is broadcast to every
 * member of the channel.
 *
 * @param pollId poll identifier.
 * @param messageId message carrying the question.
 * @param channelId channel.
 * @param creatorId member who created it.
 * @param question question.
 * @param selectionMode SINGLE or MULTIPLE.
 * @param maxSelections maximum options a voter may select.
 * @param status OPEN or CLOSED.
 * @param options options with vote counts.
 * @param totalVoters distinct voters.
 * @param createdAt creation instant.
 * @param closedAt close instant, or null.
 */
@SuppressWarnings("PMD.CommentSize")
public record PollSnapshot(
        @JsonProperty("poll_id") UUID pollId,
        @JsonProperty("message_id") UUID messageId,
        @JsonProperty("channel_id") UUID channelId,
        @JsonProperty("creator_id") UUID creatorId,
        @JsonProperty("question") String question,
        @JsonProperty("selection_mode") ChatSelectionMode selectionMode,
        @JsonProperty("max_selections") int maxSelections,
        @JsonProperty("status") ChatPollStatus status,
        @JsonProperty("options") List<ChatPollOptionResponse> options,
        @JsonProperty("total_voters") long totalVoters,
        @JsonProperty("created_at") Instant createdAt,
        @JsonProperty("closed_at") Instant closedAt) {
}
