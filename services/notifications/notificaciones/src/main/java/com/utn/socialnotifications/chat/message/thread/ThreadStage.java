package com.utn.socialnotifications.chat.message.thread;

import com.utn.socialnotifications.chat.model.ChatMessage;
import com.utn.socialnotifications.chat.model.ModerationStatus;
import com.utn.socialnotifications.chat.model.ReplyType;
import com.utn.socialnotifications.chat.repository.ChatMessageRepository;
import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Stage 4 of the send path, after authorization and before moderation: checks the message a reply
 * points at and builds the conversation around the new message for moderation.
 *
 * <p>Two steps, both without trusting the request. {@link #shapeOf} is pure and runs first: the parent
 * and the reply type have to agree, so a malformed request fails before any database access.
 * {@link #require} then reads the parent: it has to be a message the sender could have seen, in this
 * very channel. A parent of another channel, an unknown one and one nobody saw (blocked or pending)
 * all answer the same, so the ids of other channels cannot be probed.</p>
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public final class ThreadStage {

    /** Messages. */
    private final ChatMessageRepository messages;

    /** Conversation around a message. */
    private final ThreadContextProvider contexts;

    /**
     * Creates the stage.
     *
     * @param messageRepository messages.
     * @param contextProvider conversation around a message.
     */
    public ThreadStage(final ChatMessageRepository messageRepository, final ThreadContextProvider contextProvider) {
        this.messages = messageRepository;
        this.contexts = contextProvider;
    }

    /**
     * Cross-validates the parent and the reply type of a request. No database.
     *
     * @param parentMessageId message it answers, or null.
     * @param replyType name of the reply type, or null or blank for the default.
     * @return the reply type: a parent without a type is a thread reply, no parent is a direct message.
     * @throws ReplyRejectedException when they contradict each other or the type does not exist.
     */
    public static ReplyType shapeOf(final UUID parentMessageId, final String replyType) {
        ReplyType type = replyType == null || replyType.isBlank()
                ? defaultFor(parentMessageId) : parse(replyType);
        boolean answersSomething = type != ReplyType.DIRECT;
        if (answersSomething != (parentMessageId != null)) {
            throw new ReplyRejectedException(ReplyRejection.INVALID_REPLY);
        }
        return type;
    }

    /**
     * Checks the parent and builds the context moderation receives.
     *
     * @param channelId channel the message is sent to.
     * @param parentMessageId message it answers, or null.
     * @param type kind of reply, already cross-validated by {@link #shapeOf}.
     * @param reference instant the message lands.
     * @return the conversation around the message.
     * @throws ReplyRejectedException when the parent is not acceptable.
     */
    public ThreadContext require(final UUID channelId, final UUID parentMessageId, final ReplyType type,
                                 final Instant reference) {
        if (parentMessageId != null) {
            ChatMessage parent = messages.findById(parentMessageId)
                    .filter(found -> found.getChannelId().equals(channelId))
                    .filter(found -> found.getModerationStatus() != ModerationStatus.BLOCKED
                            && found.getModerationStatus() != ModerationStatus.PENDING)
                    .orElseThrow(() -> new ReplyRejectedException(ReplyRejection.PARENT_NOT_FOUND));
            if (type == ReplyType.THREAD_REPLY && parent.getParentMessageId() != null) {
                throw new ReplyRejectedException(ReplyRejection.NESTED_THREAD);
            }
        }
        return contexts.contextFor(channelId, parentMessageId, reference);
    }

    private static ReplyType defaultFor(final UUID parentMessageId) {
        return parentMessageId == null ? ReplyType.DIRECT : ReplyType.THREAD_REPLY;
    }

    private static ReplyType parse(final String replyType) {
        try {
            return ReplyType.valueOf(replyType);
        } catch (IllegalArgumentException unknown) {
            throw new ReplyRejectedException(ReplyRejection.INVALID_REPLY, unknown);
        }
    }
}
