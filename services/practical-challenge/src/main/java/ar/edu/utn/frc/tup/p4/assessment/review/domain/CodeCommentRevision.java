package ar.edu.utn.frc.tup.p4.assessment.review.domain;

import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

/**
 * One append-only revision of a published {@link CodeComment}.
 *
 * @param revisionId the revision identifier
 * @param commentId the revised comment
 * @param revision monotonically increasing revision number starting at 1
 * @param action EDIT or RETRACT
 * @param startLine effective first line for EDIT, null for RETRACT
 * @param endLine effective last line for EDIT, null for RETRACT
 * @param body effective comment text for EDIT, null for RETRACT
 * @param suggestion effective replacement for EDIT, or null
 * @param editorId the author who applied the revision
 * @param createdAt when the revision was recorded
 */
@SuppressWarnings("PMD.CommentSize")
public record CodeCommentRevision(UUID revisionId, UUID commentId, int revision, Action action,
        Integer startLine, Integer endLine, String body, String suggestion, String editorId, Instant createdAt) {

    /** Revision kind. */
    public enum Action {
        /** Replaces the effective line range, body and suggestion. */
        EDIT,
        /** Logically retracts the published comment. */
        RETRACT;

        /**
         * Parses a stored action name.
         * @param value the stored name
         * @return the action
         */
        public static Action parse(String value) {
            return valueOf(value.trim().toUpperCase(Locale.ROOT));
        }
    }
}
