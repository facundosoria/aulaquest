package com.utn.socialnotifications.chat.message;

import com.utn.socialnotifications.chat.message.thread.ThreadContext;
import java.util.UUID;

/**
 * Moderation seam. The moderation owner provides the real implementation: dictionary first, then the LLM.
 */
@FunctionalInterface
@SuppressWarnings("PMD.CommentSize")
public interface ModerationPort {

    /**
     * Moderates the text of one message before it is stored.
     *
     * @param messageId identifier the message will be stored with. It is the idempotency key of the
     *                  moderation contract: the same message evaluated twice must be recognised.
     * @param content message text.
     * @param context the conversation around the message (the two before it and, when there is one, the
     *                one after it), so the text is not judged in isolation. Never null, possibly empty.
     * @return whether the message may enter the room.
     */
    ModerationVerdict moderate(UUID messageId, String content, ThreadContext context);

    /**
     * Moderates the text of one message before it is stored, including course cohort and sender identity (C5).
     *
     * @param messageId identifier the message will be stored with.
     * @param courseCohortId course cohort identifier, null for staff 1:1 chats.
     * @param senderId author identifier.
     * @param content message text.
     * @param context the conversation around the message.
     * @return whether the message may enter the room.
     */
    default ModerationVerdict moderate(
            final UUID messageId,
            final UUID courseCohortId,
            final UUID senderId,
            final String content,
            final ThreadContext context) {
        return null;
    }

    /**
     * Writes a block incident for a specific message after its row exists in the database. The
     * incident is recorded during {@link #moderate}, and inserting it earlier breaks the foreign key.
     *
     * @param messageId unique identifier of the message whose incident is pending persistence.
     */
    default void persistPendingIncident(final UUID messageId) {
        // No-op: the dictionary implementation writes the incident during moderate().
    }

    /**
     * Retrieves the moderation severity evaluated for the message, if known.
     *
     * @param messageId unique message identifier.
     * @return evaluated severity, or null if unclassified or unknown.
     */
    default com.utn.socialnotifications.chat.moderation.model.ModerationSeverity lastSeverity(final UUID messageId) {
        return null;
    }
}
