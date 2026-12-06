package ar.edu.utn.frc.tup.p4.assessment.review.domain;

import java.time.Instant;
import java.util.UUID;

/**
 * A comment on a line range of the submitted code, optionally with a replacement.
 *
 * <p>For published comments, {@code revision}, {@code editedAt} and {@code retractedAt} reflect
 * append-only revisions while the original row remains immutable for grading reproducibility.
 *
 * @param commentId the comment
 * @param reviewId the review it belongs to
 * @param path the repository-relative file
 * @param startLine the first commented line, 1-based
 * @param endLine the last commented line, inclusive
 * @param body the written comment
 * @param suggestion the replacement for the range, or null; an empty text removes the range
 * @param createdAt when it was written
 * @param updatedAt the last draft edit
 * @param revision current revision number, 0 when never edited or retracted after publication
 * @param editedAt when it was last edited after publication, or null
 * @param retractedAt when it was logically retracted after publication, or null
 */
@SuppressWarnings("PMD.CommentSize")
public record CodeComment(UUID commentId, UUID reviewId, String path, int startLine, int endLine, String body,
        String suggestion, Instant createdAt, Instant updatedAt, int revision, Instant editedAt, Instant retractedAt) {

    /**
     * Creates an unrevised comment (draft or original published snapshot).
     * @param commentId the comment
     * @param reviewId the review it belongs to
     * @param path the repository-relative file
     * @param startLine the first commented line, 1-based
     * @param endLine the last commented line, inclusive
     * @param body the written comment
     * @param suggestion the replacement for the range, or null
     * @param createdAt when it was written
     * @param updatedAt the last edit
     */
    public CodeComment(UUID commentId, UUID reviewId, String path, int startLine, int endLine, String body,
            String suggestion, Instant createdAt, Instant updatedAt) {
        this(commentId, reviewId, path, startLine, endLine, body, suggestion, createdAt, updatedAt, 0, null, null);
    }

    /**
     * Whether this comment has been logically retracted after publication.
     * @return true when retracted
     */
    public boolean isRetracted() {
        return retractedAt != null;
    }
}
