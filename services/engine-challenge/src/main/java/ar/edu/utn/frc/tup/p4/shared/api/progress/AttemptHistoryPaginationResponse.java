package ar.edu.utn.frc.tup.p4.shared.api.progress;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Pagination metadata for a student attempt history query.
 *
 * @param page requested or served zero-based page number
 * @param pageSize requested page size limit
 * @param totalItems total number of candidate challenges matching the query filters
 * @param totalPages total number of pages available
 */
@Schema(description = "Pagination metadata for attempt history")
@SuppressWarnings("PMD.CommentSize")
public record AttemptHistoryPaginationResponse(
        @Schema(description = "Zero-based page number")
        int page,

        @Schema(description = "Page size limit")
        @JsonProperty("page_size")
        int pageSize,

        @Schema(description = "Total number of candidate challenges matching the query filters")
        @JsonProperty("total_items")
        long totalItems,

        @Schema(description = "Total number of pages available")
        @JsonProperty("total_pages")
        int totalPages) {
}
