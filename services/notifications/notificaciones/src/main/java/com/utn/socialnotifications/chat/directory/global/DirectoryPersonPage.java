package com.utn.socialnotifications.chat.directory.global;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;

/**
 * One page of the global chat directory.
 *
 * @param content people of the page.
 * @param page zero-based page index.
 * @param size page size.
 * @param totalElements people matching the filters.
 * @param totalPages number of pages.
 */
@SuppressWarnings("PMD.CommentSize")
public record DirectoryPersonPage(
        @JsonProperty("content") List<DirectoryPersonResponse> content,
        @JsonProperty("page") int page,
        @JsonProperty("size") int size,
        @JsonProperty("total_elements") long totalElements,
        @JsonProperty("total_pages") int totalPages) {
}
