package com.utn.socialnotifications.chat.read;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;
import java.util.UUID;

/**
 * Read state of one channel.
 *
 * @param channelId channel.
 * @param members active members with their last read instant.
 * @param page zero-based page index.
 * @param size page size.
 * @param totalElements members in the channel.
 * @param totalPages number of pages.
 */
@SuppressWarnings("PMD.CommentSize")
public record ChannelReadStateResponse(
        @JsonProperty("channel_id") UUID channelId,
        @JsonProperty("members") List<MemberReadStateResponse> members,
        @JsonProperty("page") int page,
        @JsonProperty("size") int size,
        @JsonProperty("total_elements") long totalElements,
        @JsonProperty("total_pages") int totalPages) {
}
