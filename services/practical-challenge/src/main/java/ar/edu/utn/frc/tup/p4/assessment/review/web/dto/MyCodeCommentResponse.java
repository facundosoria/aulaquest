package ar.edu.utn.frc.tup.p4.assessment.review.web.dto;

import ar.edu.utn.frc.tup.p4.assessment.review.domain.CodeComment;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;
import java.util.UUID;

/**
 * One published comment as the owning student reads it, reflecting the latest effective edit.
 *
 * <p>The comment identifier stays because the front uses it as a key, alongside revision and
 * post-publication edit metadata; retracted comments are omitted from student projections.
 *
 * @param commentId the comment, used as the front key
 * @param path the file, as it appears in the submission
 * @param startLine the first line
 * @param endLine the last line
 * @param body the effective written comment
 * @param suggestion the effective replacement, or null
 * @param revision revision number, 0 when unrevised
 * @param editedAt when it was last edited after publication, or null
 * @param retractedAt when it was logically retracted, or null
 */
@SuppressWarnings("PMD.CommentSize")
public record MyCodeCommentResponse(@JsonProperty("comment_id") UUID commentId, String path,
        @JsonProperty("start_line") int startLine, @JsonProperty("end_line") int endLine, String body,
        String suggestion, int revision, @JsonProperty("edited_at") Instant editedAt,
        @JsonProperty("retracted_at") Instant retractedAt) {

    /**
     * Maps a stored or effective comment to the student projection.
     * @param comment the comment
     * @return the response
     */
    public static MyCodeCommentResponse from(CodeComment comment) {
        return new MyCodeCommentResponse(comment.commentId(), comment.path(), comment.startLine(),
                comment.endLine(), comment.body(), comment.suggestion(), comment.revision(),
                comment.editedAt(), comment.retractedAt());
    }
}
