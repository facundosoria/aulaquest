package com.utn.socialnotifications.chat.message.thread;

import com.utn.socialnotifications.chat.model.ChatMessage;
import com.utn.socialnotifications.chat.repository.ChatMessageRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Component;

/**
 * Reads the thread context of a message from the database. Stage 4 of the send path: after
 * authorization, before moderation.
 *
 * <p>The scope is the thread of the parent when the message answers one, and the whole channel
 * otherwise; whether a message is visible is decided by the query, not here, so a hidden message
 * never reaches a position. Positions are read with two queries per scope and turned into the
 * contract's three optional ones.</p>
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public final class JpaThreadContextProvider implements ThreadContextProvider {

    /** Positions kept before the reference, which is what {@link ThreadContext#of} expects. */
    private static final int BEFORE_POSITIONS = 2;

    /** Positions kept after the reference: the nearest message only. */
    private static final int AFTER_POSITIONS = 1;

    /** Messages the context is read from. */
    private final ChatMessageRepository messages;

    /**
     * Builds the provider.
     *
     * @param messageRepository repository the context is read from.
     */
    public JpaThreadContextProvider(final ChatMessageRepository messageRepository) {
        this.messages = messageRepository;
    }

    @Override
    public ThreadContext contextFor(final UUID channelId, final UUID parentMessageId, final Instant reference) {
        List<ContextMessage> previous = oldestFirst(previousInScope(channelId, parentMessageId, reference));
        return ThreadContext.of(previous, nextInScope(channelId, parentMessageId, reference));
    }

    /**
     * Reads the messages before the reference in whichever scope applies.
     *
     * @param channelId channel the message is sent to.
     * @param parentMessageId parent of the message, or null when it answers nothing.
     * @param reference instant the message lands.
     * @return the messages before the reference, newest first.
     */
    private List<ChatMessage> previousInScope(final UUID channelId, final UUID parentMessageId,
                                             final Instant reference) {
        Limit limit = Limit.of(BEFORE_POSITIONS);
        if (parentMessageId == null) {
            return messages.findContextBeforeInChannel(channelId, reference, limit);
        }
        return messages.findContextBeforeInThread(parentMessageId, reference, limit);
    }

    /**
     * Reads the nearest message after the reference in whichever scope applies.
     *
     * @param channelId channel the message is sent to.
     * @param parentMessageId parent of the message, or null when it answers nothing.
     * @param reference instant the message lands.
     * @return the nearest message after the reference, or null when the message is sent at the tail.
     */
    private ContextMessage nextInScope(final UUID channelId, final UUID parentMessageId,
                                       final Instant reference) {
        Limit limit = Limit.of(AFTER_POSITIONS);
        List<ChatMessage> found = parentMessageId == null
                ? messages.findContextAfterInChannel(channelId, reference, limit)
                : messages.findContextAfterInThread(parentMessageId, reference, limit);
        return found.isEmpty() ? null : toContextMessage(found.get(0));
    }

    /**
     * Turns the newest-first answer of the repository into the oldest-first list the context is built
     * from.
     *
     * @param newestFirst messages before the reference, newest first.
     * @return the same messages, oldest first.
     */
    private List<ContextMessage> oldestFirst(final List<ChatMessage> newestFirst) {
        List<ContextMessage> previous = new ArrayList<>(newestFirst.size());
        for (ChatMessage message : newestFirst) {
            previous.add(toContextMessage(message));
        }
        Collections.reverse(previous);
        return previous;
    }

    /**
     * Maps a stored message to what moderation sees of it.
     *
     * @param message stored message.
     * @return the context message.
     */
    private static ContextMessage toContextMessage(final ChatMessage message) {
        return new ContextMessage(message.getId(), message.getAuthorId(), message.getAuthorRole(),
                message.getContent(), message.getCreatedAt());
    }
}
