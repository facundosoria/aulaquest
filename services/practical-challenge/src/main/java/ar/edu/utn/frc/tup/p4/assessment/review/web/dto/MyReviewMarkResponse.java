package ar.edu.utn.frc.tup.p4.assessment.review.web.dto;

import ar.edu.utn.frc.tup.p4.assessment.review.domain.AttemptReviewMark;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;

/**
 * The review mark a student may read.
 *
 * <p>This is a different projection, not the teacher response filtered in the browser: it
 * carries no mark identifier, no author and no cited facts. A student cannot learn from the
 * network tab which events the review was built on.
 *
 * @param motive what the course determined
 * @param severity how much it weighs
 * @param state where the review stands
 * @param rationale the written argument
 * @param confirmedAt when it was affirmed
 */
@SuppressWarnings("PMD.CommentSize")
public record MyReviewMarkResponse(String motive, String severity, String state, String rationale,
        @JsonProperty("confirmed_at") Instant confirmedAt) {

    /**
     * Maps the domain mark to the student projection.
     * @param mark the mark
     * @return the response
     */
    public static MyReviewMarkResponse from(AttemptReviewMark mark) {
        return new MyReviewMarkResponse(mark.motive().name(), mark.severity().name(), mark.state().name(),
                mark.rationale(), mark.confirmedAt());
    }
}
