package com.utn.socialnotifications.chat.broadcast;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;

/**
 * One page of messages inside a diffusion campaign.
 *
 * @param content messages in the page, newest first.
 * @param page zero-based page index.
 * @param size page size.
 * @param totalElements messages in total.
 * @param totalPages number of pages.
 */
@SuppressWarnings("PMD.CommentSize")
public record BroadcastMessagePage(
        @JsonProperty("content") List<BroadcastMessageSummary> content,
        @JsonProperty("page") int page,
        @JsonProperty("size") int size,
        @JsonProperty("total_elements") long totalElements,
        @JsonProperty("total_pages") int totalPages) {
}
