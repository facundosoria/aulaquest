package com.utn.socialnotifications.chat.message;

/**
 * Outcome of the moderation port.
 */
@SuppressWarnings("PMD.CommentSize")
public enum ModerationVerdict {

    /** The message may enter the room. */
    PASS,

    /** The message stays out of the room, the group and the thread. */
    BLOCKED,

    /**
     * The evaluator did not answer in time or failed. Fail-closed: the message is kept, as pending, and
     * is not delivered until it is evaluated again.
     */
    DEFERRED
}
