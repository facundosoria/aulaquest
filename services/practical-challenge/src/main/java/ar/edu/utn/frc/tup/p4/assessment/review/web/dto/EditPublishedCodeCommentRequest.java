package ar.edu.utn.frc.tup.p4.assessment.review.web.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * New values of a published comment written by the caller, guarded by optimistic concurrency.
 * The path cannot change.
 *
 * @param startLine the first line, 1-based
 * @param endLine the last line, inclusive
 * @param body the written comment
 * @param suggestion the replacement, or null to drop it
 * @param expectedRevision optimistic concurrency revision expected by the caller
 */
@SuppressWarnings("PMD.CommentSize")
public record EditPublishedCodeCommentRequest(@JsonProperty("start_line") Integer startLine,
        @JsonProperty("end_line") Integer endLine, String body, String suggestion,
        @JsonProperty("expected_revision") Integer expectedRevision) {
}
