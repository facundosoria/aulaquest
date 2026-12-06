package com.utn.socialnotifications.chat.directory;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.io.Serializable;
import java.util.List;

/**
 * A page of the Users directory search (HU3/5, T04).
 *
 * @param content accounts of the page.
 * @param page zero-based page index.
 * @param size page size.
 * @param totalElements total matching accounts.
 * @param totalPages total number of pages.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
@SuppressWarnings("PMD.CommentSize")
public record DirectorySearchPage(
        @JsonProperty("content") List<DirectoryEntry> content,
        @JsonProperty("page") int page,
        @JsonProperty("size") int size,
        @JsonProperty("total_elements") long totalElements,
        @JsonProperty("total_pages") int totalPages) implements Serializable {
}
