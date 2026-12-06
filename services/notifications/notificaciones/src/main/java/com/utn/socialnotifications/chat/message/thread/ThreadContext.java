package com.utn.socialnotifications.chat.message.thread;

import java.util.List;
import java.util.Optional;

/**
 * The conversation around a message that is about to be stored: the two messages before it
 * ({@code -2} and {@code -1}) and, optionally, the one after it ({@code +1}). It is handed to the
 * moderation stage as metadata so the text is not judged in isolation.
 *
 * <p>Any position can be absent: a thread with fewer than two previous messages, or a message sent at
 * the tail, has no {@code +1}. An absent position is never an error.</p>
 *
 * @param minusTwo the second message before the reference, the older one.
 * @param minusOne the message right before the reference.
 * @param plusOne the message right after the reference, only when one already exists.
 */
@SuppressWarnings("PMD.CommentSize")
public record ThreadContext(Optional<ContextMessage> minusTwo, Optional<ContextMessage> minusOne,
                            Optional<ContextMessage> plusOne) {

    /** Number of messages kept before the reference. */
    private static final int BEFORE = 2;

    /**
     * Builds the context from what the thread holds around the reference.
     *
     * @param previousOldestFirst the messages before the reference, oldest first. Only the nearest two
     *                            are kept.
     * @param next the message right after the reference, or null when there is none.
     * @return the context.
     */
    public static ThreadContext of(final List<ContextMessage> previousOldestFirst, final ContextMessage next) {
        int size = previousOldestFirst.size();
        Optional<ContextMessage> one = size >= 1 ? Optional.of(previousOldestFirst.get(size - 1)) : Optional.empty();
        Optional<ContextMessage> two = size >= BEFORE
                ? Optional.of(previousOldestFirst.get(size - BEFORE)) : Optional.empty();
        return new ThreadContext(two, one, Optional.ofNullable(next));
    }

    /**
     * Context with no message at all, as for the first message of a conversation.
     *
     * @return the empty context.
     */
    public static ThreadContext empty() {
        return new ThreadContext(Optional.empty(), Optional.empty(), Optional.empty());
    }

    /**
     * Whether no position is filled.
     *
     * @return true when there is nothing around the reference.
     */
    public boolean isEmpty() {
        return minusTwo.isEmpty() && minusOne.isEmpty() && plusOne.isEmpty();
    }
}
