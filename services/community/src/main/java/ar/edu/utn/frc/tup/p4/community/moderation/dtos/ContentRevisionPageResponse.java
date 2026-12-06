package ar.edu.utn.frc.tup.p4.community.moderation.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;

/**
 * One page of the revision history of a piece of content, newest first.
 *
 * @param items revisions of the requested page
 * @param page zero-based page index
 * @param size requested page size
 * @param total revisions of that content
 */
public record ContentRevisionPageResponse(
        @JsonProperty("items") List<ContentRevisionItemResponse> items,
        @JsonProperty("page") int page,
        @JsonProperty("size") int size,
        @JsonProperty("total") long total
) {
}
