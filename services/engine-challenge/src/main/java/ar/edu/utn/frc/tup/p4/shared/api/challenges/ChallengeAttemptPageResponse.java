package ar.edu.utn.frc.tup.p4.shared.api.challenges;

import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptStatusResponse;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * One page of the attempts of a challenge for professor review, newest first (issue #493).
 * Same explicit page shape as the other engine listings.
 *
 * @param content attempts of this page
 * @param page zero-based page index
 * @param size requested page size
 * @param totalElements attempts matching the filters
 * @param totalPages pages available for the filters
 */
@SuppressWarnings("PMD.CommentSize")
@Schema(description = "Page of the attempts of a challenge, newest first")
public record ChallengeAttemptPageResponse(
        @Schema(description = "Attempts of this page, newest first")
        List<AttemptStatusResponse> content,
        @Schema(description = "Zero-based page index")
        int page,
        @Schema(description = "Requested page size")
        int size,
        @Schema(description = "Attempts matching the filters")
        @JsonProperty("total_elements")
        long totalElements,
        @Schema(description = "Pages available for the filters")
        @JsonProperty("total_pages")
        int totalPages
) {
}
