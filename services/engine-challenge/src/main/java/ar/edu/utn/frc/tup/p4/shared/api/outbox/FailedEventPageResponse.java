package ar.edu.utn.frc.tup.p4.shared.api.outbox;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import org.springframework.data.domain.Page;

/**
 * Page of failed outbox events, with the same shape as the other engine listings instead of Spring's
 * {@link Page} serialization, so its wire names can follow the snake_case convention.
 *
 * @param content failed events in this page
 * @param page zero-based page number
 * @param size requested page size
 * @param totalElements total failed events
 * @param totalPages total pages
 */
@SuppressWarnings("PMD.CommentSize")
@Schema(description = "Page of failed outbox events")
public record FailedEventPageResponse(
        @Schema(description = "Failed events in this page")
        List<FailedEventResponse> content,
        @Schema(description = "Zero-based page number")
        int page,
        @Schema(description = "Requested page size")
        int size,
        @Schema(description = "Total failed events")
        @JsonProperty("total_elements")
        long totalElements,
        @Schema(description = "Total pages")
        @JsonProperty("total_pages")
        int totalPages) {

    /** Copies a query page into the HTTP shape.
     * @param page query result
     * @return page body
     */
    public static FailedEventPageResponse of(Page<FailedEventResponse> page) {
        return new FailedEventPageResponse(List.copyOf(page.getContent()), page.getNumber(), page.getSize(),
                page.getTotalElements(), page.getTotalPages());
    }
}
