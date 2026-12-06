package com.utn.socialnotifications.chat.request;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;

/**
 * One page of requests.
 *
 * @param content requests of the page.
 * @param page zero-based page index.
 * @param size page size.
 * @param totalElements requests in total.
 * @param totalPages number of pages.
 * @param <T> kind of row.
 */
@SuppressWarnings("PMD.CommentSize")
public record RequestPage<T>(
        @JsonProperty("content") List<T> content,
        @JsonProperty("page") int page,
        @JsonProperty("size") int size,
        @JsonProperty("total_elements") long totalElements,
        @JsonProperty("total_pages") int totalPages) {
}
