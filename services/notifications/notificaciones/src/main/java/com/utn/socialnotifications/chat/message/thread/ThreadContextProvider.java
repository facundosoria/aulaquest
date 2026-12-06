package com.utn.socialnotifications.chat.message.thread;

import java.time.Instant;
import java.util.UUID;

/**
 * Finds the conversation around a message. Stage 4 of the send path: after authorization, before
 * moderation.
 *
 * <p><b>Scope.</b> When {@code parentMessageId} is present the scope is the thread of that parent (the
 * parent and its replies, oldest first); otherwise it is the whole channel. <b>Reference.</b> The
 * instant the new message lands. {@code -1} is the latest message of the scope created before the
 * reference and {@code -2} the one before it; {@code +1} is the earliest message created after it, which
 * is absent when the message is sent at the tail. Only messages that are visible in the room count
 * (never a blocked or pending one).</p>
 */
@FunctionalInterface
@SuppressWarnings("PMD.CommentSize")
public interface ThreadContextProvider {

    /**
     * Builds the context of a message.
     *
     * @param channelId channel the message is sent to.
     * @param parentMessageId parent of the message, or null for a message that answers nothing.
     * @param reference instant the message lands.
     * @return the context, empty when the scope holds nothing around the reference.
     */
    ThreadContext contextFor(UUID channelId, UUID parentMessageId, Instant reference);
}
