package ar.edu.utn.frc.tup.p4.assessment.review.web.dto;

import ar.edu.utn.frc.tup.p4.assessment.review.application.AttemptCodeReviewService.ReviewThread;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * One review round with its comments.
 *
 * @param reviewId the review
 * @param submissionSha the frozen submission the comments point at
 * @param reviewerId the professor who wrote it
 * @param state DRAFT or PUBLISHED
 * @param summary the closing summary, or null
 * @param createdAt when the draft was started
 * @param updatedAt the last change
 * @param publishedAt when it was published, or null
 * @param comments the comments in reading order
 */
@SuppressWarnings("PMD.CommentSize")
public record CodeReviewResponse(@JsonProperty("review_id") UUID reviewId,
        @JsonProperty("submission_sha") String submissionSha, @JsonProperty("reviewer_id") String reviewerId,
        String state, String summary, @JsonProperty("created_at") Instant createdAt,
        @JsonProperty("updated_at") Instant updatedAt, @JsonProperty("published_at") Instant publishedAt,
        List<CodeCommentResponse> comments) {

    /**
     * Maps a review with its comments to the answer.
     * @param thread the review and its comments
     * @return the answer
     */
    public static CodeReviewResponse from(ReviewThread thread) {
        var review = thread.review();
        return new CodeReviewResponse(review.reviewId(), review.submissionSha(), review.reviewerId(),
                review.state().name(), review.summary(), review.createdAt(), review.updatedAt(),
                review.publishedAt(), thread.comments().stream().map(CodeCommentResponse::from).toList());
    }
}
