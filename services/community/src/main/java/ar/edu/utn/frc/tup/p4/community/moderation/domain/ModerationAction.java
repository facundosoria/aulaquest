package ar.edu.utn.frc.tup.p4.community.moderation.domain;

/**
 * Moderation action applied to a post, an answer or a comment. HIDE and RESTORE
 * apply to the three kinds of content; the others apply to posts only. Only the
 * sanctions require a reason (see {@link #requiresReason()}).
 */
public enum ModerationAction {

    /** Hides the content: posts become HIDDEN, answers and comments is_hidden. */
    HIDE(true),

    /** Returns hidden content to the state it had before being hidden. */
    RESTORE(false),

    /** Marks a question as a duplicate of a canonical question of its cohort. */
    DUPLICATE(true),

    /** Toggles the featured state of a question post. */
    FEATURE(false),

    /** Closes an open post: it stops accepting answers. */
    CLOSE(true),

    /** Reopens a closed post. */
    REOPEN(false),

    /** Locks an open or closed post against votes, answers and comments. */
    LOCK(true),

    /** Unlocks a locked post, returning it to the status it had before the lock. */
    UNLOCK(false);

    /** Whether the action needs a written reason; the reversible ones do not. */
    private final boolean reasonRequired;

    ModerationAction(final boolean pReasonRequired) {
        this.reasonRequired = pReasonRequired;
    }

    /**
     * Sanctions (hide, duplicate, close, lock) need a reason for the audit and the
     * author; undoing one (restore, reopen, unlock) or featuring does not.
     *
     * @return true when a request without a reason must be rejected
     */
    public boolean requiresReason() {
        return reasonRequired;
    }
}
