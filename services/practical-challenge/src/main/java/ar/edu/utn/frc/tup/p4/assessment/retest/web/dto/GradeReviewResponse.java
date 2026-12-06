package ar.edu.utn.frc.tup.p4.assessment.retest.web.dto;

import ar.edu.utn.frc.tup.p4.assessment.retest.application.GradeReviewService.GradeReview;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;

/**
 * Whether the grade of an attempt was revised because the tests of its challenge were corrected. It says only
 * that, when and how many times: never who revised it, the reason a professor wrote or the previous grade.
 *
 * @param reviewed whether the grade was revised
 * @param reviewedAt when the latest revision was confirmed, or null
 * @param reasonKind the kind of change ({@code TESTS_CHANGED}), or null
 * @param reviewCount how many revisions were applied
 */
@SuppressWarnings("PMD.CommentSize")
public record GradeReviewResponse(@JsonProperty("reviewed") boolean reviewed,
        @JsonProperty("reviewed_at") Instant reviewedAt, @JsonProperty("reason_kind") String reasonKind,
        @JsonProperty("review_count") int reviewCount) {

    /**
     * Maps what the service read.
     * @param review the revisions of the grade
     * @return the answer
     */
    public static GradeReviewResponse from(GradeReview review) {
        return new GradeReviewResponse(review.reviewed(), review.reviewedAt(), review.reasonKind(),
                review.reviewCount());
    }
}
