package ar.edu.utn.frc.tup.p4.assessment.review.web.dto;

import ar.edu.utn.frc.tup.p4.assessment.review.application.AttemptCodeReviewService.ReviewThread;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;
import java.util.List;

/**
 * One published review round as the owning student reads it.
 *
 * <p>This is a projection, not the teacher response with fields hidden in the browser. It carries
 * no review identifier, no reviewer and no frozen submission SHA: the student reads the comments
 * on their own code and nothing about who wrote them or how the round was stored.
 *
 * @param summary the closing summary, or null
 * @param publishedAt when the round was published
 * @param comments the comments in reading order
 */
@SuppressWarnings("PMD.CommentSize")
public record MyCodeReviewResponse(String summary, @JsonProperty("published_at") Instant publishedAt,
        List<MyCodeCommentResponse> comments) {

    /**
     * Maps a published review with its comments to the student projection.
     * @param thread the review and its comments
     * @return the response
     */
    public static MyCodeReviewResponse from(ReviewThread thread) {
        return new MyCodeReviewResponse(thread.review().summary(), thread.review().publishedAt(),
                thread.comments().stream()
                        .filter(comment -> !comment.isRetracted())
                        .map(MyCodeCommentResponse::from)
                        .toList());
    }
}
