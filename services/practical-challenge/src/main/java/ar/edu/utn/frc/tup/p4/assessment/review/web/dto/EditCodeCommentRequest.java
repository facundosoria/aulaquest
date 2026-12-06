package ar.edu.utn.frc.tup.p4.assessment.review.web.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * New values of a comment on the caller's draft. The path cannot change.
 *
 * @param startLine the first line, 1-based
 * @param endLine the last line, inclusive
 * @param body the written comment
 * @param suggestion the replacement, or null to drop it
 */
public record EditCodeCommentRequest(@JsonProperty("start_line") Integer startLine,
        @JsonProperty("end_line") Integer endLine, String body, String suggestion) {
}
