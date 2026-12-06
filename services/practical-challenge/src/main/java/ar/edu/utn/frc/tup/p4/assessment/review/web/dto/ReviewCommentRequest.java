package ar.edu.utn.frc.tup.p4.assessment.review.web.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Body of a new or edited review comment.
 *
 * @param path the file of the frozen submission
 * @param startLine the first line of the range
 * @param endLine the last line of the range
 * @param body the comment
 * @param suggestion optional replacement of the range, or null
 */
@SuppressWarnings("PMD.CommentSize")
public record ReviewCommentRequest(
        @JsonProperty("path") String path,
        @JsonProperty("start_line") Integer startLine,
        @JsonProperty("end_line") Integer endLine,
        @JsonProperty("body") String body,
        @JsonProperty("suggestion") @JsonInclude(JsonInclude.Include.ALWAYS) String suggestion) {
}
