package com.utn.socialnotifications.chat.model;

/**
 * Where a message stands in the moderation pipeline.
 *
 * <p>{@link #PENDING} is a message nobody sees: not the recipient, not the rest of the group, not
 * its own thread. Archiving the course neither publishes nor deletes it.</p>
 */
@SuppressWarnings("PMD.CommentSize")
public enum ModerationStatus {

    /** Not evaluated yet. */
    NOT_EVALUATED,

    /** Waiting for a deferred verdict. Held back from the room meanwhile. */
    PENDING,

    /** Cleared. Delivered normally. */
    ALLOWED,

    /** Blocked. Only its author learns about it, without the reason. */
    BLOCKED
}
