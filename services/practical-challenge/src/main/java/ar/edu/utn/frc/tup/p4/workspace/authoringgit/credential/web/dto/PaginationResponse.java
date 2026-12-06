package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.web.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Pagination block of a collection envelope.
 *
 * @param page zero-based page index
 * @param pageSize requested page size
 * @param totalItems exact total of the same owner and organization
 * @param totalPages total number of pages
 */
public record PaginationResponse(
        @JsonProperty("page") int page,
        @JsonProperty("page_size") int pageSize,
        @JsonProperty("total_items") long totalItems,
        @JsonProperty("total_pages") int totalPages) {
}
