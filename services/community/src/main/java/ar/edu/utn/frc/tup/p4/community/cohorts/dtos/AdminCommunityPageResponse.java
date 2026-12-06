package ar.edu.utn.frc.tup.p4.community.cohorts.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * Paged response of admin community summaries.
 *
 * @param items community summaries of the page
 * @param page zero-based page index
 * @param size page size
 * @param total total matching elements
 */
@Schema(description = "Pagina de comunidades administradas")
@SuppressWarnings("PMD.CommentSize")
public record AdminCommunityPageResponse(
        @JsonProperty("items") List<AdminCommunitySummaryResponse> items,
        @JsonProperty("page") int page,
        @JsonProperty("size") int size,
        @JsonProperty("total") long total
) {
}
