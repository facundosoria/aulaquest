package com.utn.socialnotifications.chat.message;

import com.utn.socialnotifications.chat.model.ChatMessage;

/**
 * Hand-off seam after a message is stored. The Kafka event ({@code CHAT_MESSAGE_SENT} on
 * {@code chat.events}), live state and delivery are all implementations of it.
 *
 * <p>Contract for implementations. Every {@code MessageFanout} bean is called, in no particular order,
 * <strong>after the transaction of the send path committed</strong>: the row is already visible to every
 * other connection and replica, so an announcement that carries only identifiers can be resolved from the
 * database. If the transaction does not commit, nobody is called. A {@link RuntimeException} thrown by
 * one is caught and logged by the caller: it never undoes the store (it is already committed) and never
 * stops the other implementations. An implementation should still stay short and not block, because the
 * sender waits for it.
 *
 * <p>{@link #delivered(ChatMessage)} is called only for a message that may enter the room, that is, one
 * whose moderation status is {@code ALLOWED}. A message moderation left out (blocked, or pending) is
 * never delivered: it does not enter the room, the group or the thread.
 * {@link #blocked(ChatMessage)} is called for a message moderation blocked: it is stored for the
 * appeal. It is reserved for retracting something already shown when a deferred moderation decides.
 */
@FunctionalInterface
@SuppressWarnings("PMD.CommentSize")
public interface MessageFanout {

    /**
     * Called once per implementation, after an allowed message is stored.
     *
     * @param message the stored message.
     */
    void delivered(ChatMessage message);

    /**
     * Called once per implementation, after a blocked message is stored. Does nothing by default.
     *
     * @param message the stored, blocked message.
     */
    default void blocked(final ChatMessage message) {
        // Most implementations have nothing to do with a blocked message.
    }
}
