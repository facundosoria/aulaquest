package ar.edu.utn.frc.tup.p4.assessment.review.web.dto;

import ar.edu.utn.frc.tup.p4.assessment.review.domain.CodeReviewSummary;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * One summary grouping published comments, as the owning student reads it.
 * Retracted comments are filtered out of {@code comment_ids}; summaries with no remaining
 * visible comments are still returned with their text. Like {@link MyCodeReviewResponse},
 * author identity is omitted from the student projection.
 *
 * @param summaryId the summary identifier
 * @param title optional title, or null
 * @param body the summary text
 * @param createdAt when it was created
 * @param updatedAt the last update
 * @param commentIds ordered visible comment identifiers
 */
@SuppressWarnings("PMD.CommentSize")
public record MyCodeReviewSummaryResponse(@JsonProperty("summary_id") UUID summaryId,
        String title, String body, @JsonProperty("created_at") Instant createdAt,
        @JsonProperty("updated_at") Instant updatedAt, @JsonProperty("comment_ids") List<UUID> commentIds) {

    /**
     * Maps a filtered domain summary to the student projection.
     * @param summary the summary
     * @return the response
     */
    public static MyCodeReviewSummaryResponse from(CodeReviewSummary summary) {
        return new MyCodeReviewSummaryResponse(summary.summaryId(), summary.title(), summary.body(),
                summary.createdAt(), summary.updatedAt(), summary.commentIds());
    }
}
