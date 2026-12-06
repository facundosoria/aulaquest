package ar.edu.utn.frc.tup.p4.community.posts.dtos;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.util.List;

/**
 * One page of the feed.
 * @param items visible posts of the requested page
 * @param page zero-based page index
 * @param size requested page size
 * @param total visible posts matching every filter
 * @param lockedCount resolutions not visible yet (D18); only in the resolutions tab
 * @param unlocksAt estimated release of the locked resolutions of a single challenge
 */
// One @param per record component exceeds the PMD comment size limit.
@SuppressWarnings("PMD.CommentSize")
public record FeedPageResponse(
        @JsonProperty("items") List<FeedItemResponse> items,
        @JsonProperty("page") int page,
        @JsonProperty("size") int size,
        @JsonProperty("total") long total,
        @JsonInclude(JsonInclude.Include.NON_NULL) @JsonProperty("locked_count") Long lockedCount,
        @JsonInclude(JsonInclude.Include.NON_NULL) @JsonProperty("unlocks_at") Instant unlocksAt
) {
}
