package ar.edu.utn.frc.tup.p4.assessment.review.web.dto;

import ar.edu.utn.frc.tup.p4.assessment.review.domain.CodeComment;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.UUID;

/**
 * One line comment of a review round, in the desktop contract.
 *
 * @param commentId the comment
 * @param path the file
 * @param startLine the first line
 * @param endLine the last line
 * @param body the comment
 * @param suggestion optional replacement, or null
 */
@SuppressWarnings("PMD.CommentSize")
public record ReviewCommentResponse(
        @JsonProperty("comment_id") UUID commentId,
        @JsonProperty("path") String path,
        @JsonProperty("start_line") int startLine,
        @JsonProperty("end_line") int endLine,
        @JsonProperty("body") String body,
        @JsonProperty("suggestion") @JsonInclude(JsonInclude.Include.ALWAYS) String suggestion) {

    /**
     * Maps a stored comment.
     * @param comment the comment
     * @return the response
     */
    public static ReviewCommentResponse from(CodeComment comment) {
        return new ReviewCommentResponse(comment.commentId(), comment.path(), comment.startLine(),
                comment.endLine(), comment.body(), comment.suggestion());
    }
}
