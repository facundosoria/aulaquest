package ar.edu.utn.frc.tup.p4.assessment.review.web.dto;

import ar.edu.utn.frc.tup.p4.assessment.review.domain.CodeReviewSummary;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * One summary grouping published comments, as the professor reads and mutates it.
 *
 * @param summaryId the summary identifier
 * @param authorId the professor who wrote it
 * @param title optional title, or null
 * @param body the summary text
 * @param version optimistic concurrency version
 * @param createdAt when it was created
 * @param updatedAt the last update
 * @param commentIds ordered comment identifiers grouped by this summary
 */
@SuppressWarnings("PMD.CommentSize")
public record CodeReviewSummaryResponse(@JsonProperty("summary_id") UUID summaryId,
        @JsonProperty("author_id") String authorId, String title, String body, int version,
        @JsonProperty("created_at") Instant createdAt, @JsonProperty("updated_at") Instant updatedAt,
        @JsonProperty("comment_ids") List<UUID> commentIds) {

    /**
     * Maps a domain summary to the teacher wire response.
     * @param summary the summary
     * @return the response
     */
    public static CodeReviewSummaryResponse from(CodeReviewSummary summary) {
        return new CodeReviewSummaryResponse(summary.summaryId(), summary.authorId(), summary.title(),
                summary.body(), summary.version(), summary.createdAt(), summary.updatedAt(),
                summary.commentIds());
    }
}
