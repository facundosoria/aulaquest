package ar.edu.utn.frc.tup.p4.assessment.review.web.dto;

/**
 * A requested state transition for one review mark.
 *
 * @param state the target state
 * @param note an optional explanation, appended to the immutable trail
 */
@SuppressWarnings("PMD.CommentSize")
public record ChangeReviewMarkStateRequest(String state, String note) {
}
