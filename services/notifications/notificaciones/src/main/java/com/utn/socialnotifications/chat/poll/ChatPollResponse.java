package com.utn.socialnotifications.chat.poll;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Poll as the client sees it.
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
 * @param myOptionIds options selected by the caller.
 * @param canClose true for the creator, a professor or an admin.
 * @param createdAt creation instant.
 * @param closedAt close instant, or null.
 */
@SuppressWarnings("PMD.CommentSize")
public record ChatPollResponse(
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
        @JsonProperty("my_option_ids") List<UUID> myOptionIds,
        @JsonProperty("can_close") boolean canClose,
        @JsonProperty("created_at") Instant createdAt,
        @JsonProperty("closed_at") Instant closedAt) {
}
