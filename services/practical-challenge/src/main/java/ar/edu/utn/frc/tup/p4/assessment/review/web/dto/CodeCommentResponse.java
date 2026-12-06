package ar.edu.utn.frc.tup.p4.assessment.review.web.dto;

import ar.edu.utn.frc.tup.p4.assessment.review.domain.CodeComment;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;
import java.util.UUID;

/**
 * One code review comment as the professor reads it.
 *
 * @param commentId the comment
 * @param path the file
 * @param startLine the first line
 * @param endLine the last line
 * @param body the written comment
 * @param suggestion the replacement, or null
 * @param createdAt when it was written
 * @param updatedAt the last draft edit
 * @param revision revision number, 0 when unrevised
 * @param editedAt when it was last edited after publication, or null
 * @param retractedAt when it was logically retracted after publication, or null
 */
@SuppressWarnings("PMD.CommentSize")
public record CodeCommentResponse(@JsonProperty("comment_id") UUID commentId, String path,
        @JsonProperty("start_line") int startLine, @JsonProperty("end_line") int endLine, String body,
        String suggestion, @JsonProperty("created_at") Instant createdAt,
        @JsonProperty("updated_at") Instant updatedAt, int revision,
        @JsonProperty("edited_at") Instant editedAt,
        @JsonProperty("retracted_at") Instant retractedAt) {

    /**
     * Maps a stored or effective comment to its answer.
     * @param comment the comment
     * @return the answer
     */
    public static CodeCommentResponse from(CodeComment comment) {
        return new CodeCommentResponse(comment.commentId(), comment.path(), comment.startLine(),
                comment.endLine(), comment.body(), comment.suggestion(), comment.createdAt(), comment.updatedAt(),
                comment.revision(), comment.editedAt(), comment.retractedAt());
    }
}
