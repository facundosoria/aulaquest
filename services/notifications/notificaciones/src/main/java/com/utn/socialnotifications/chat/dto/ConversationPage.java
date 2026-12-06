package com.utn.socialnotifications.chat.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.io.Serializable;
import java.util.List;

/**
 * Paginated response wrapper for conversations.
 *
 * @param content conversations on the current page.
 * @param page zero-based page index.
 * @param size requested page size.
 * @param totalElements total number of conversations available.
 * @param totalPages total number of pages.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
@SuppressWarnings("PMD.CommentSize")
public record ConversationPage(
        @JsonProperty("content") List<ConversationResponse> content,
        @JsonProperty("page") int page,
        @JsonProperty("size") int size,
        @JsonProperty("total_elements") long totalElements,
        @JsonProperty("total_pages") int totalPages) implements Serializable {

    /**
     * CamelCase alias for totalElements to maintain frontend compatibility.
     *
     * @return total elements.
     */
    @JsonProperty("totalElements")
    public long totalElementsCamel() {
        return totalElements;
    }

    /**
     * CamelCase alias for totalPages to maintain frontend compatibility.
     *
     * @return total pages.
     */
    @JsonProperty("totalPages")
    public int totalPagesCamel() {
        return totalPages;
    }
}
