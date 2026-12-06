package ar.edu.utn.frc.tup.p4.assessment.review.web.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * A new comment on the caller's draft.
 *
 * @param path the file, as it appears in the submission
 * @param startLine the first line, 1-based
 * @param endLine the last line, inclusive
 * @param body the written comment
 * @param suggestion the optional replacement; empty removes the range
 */
@SuppressWarnings("PMD.CommentSize")
public record CreateCodeCommentRequest(String path, @JsonProperty("start_line") Integer startLine,
        @JsonProperty("end_line") Integer endLine, String body, String suggestion) {
}
