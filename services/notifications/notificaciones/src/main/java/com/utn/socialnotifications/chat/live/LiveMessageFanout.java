package com.utn.socialnotifications.chat.live;

import com.utn.socialnotifications.chat.message.MessageFanout;
import com.utn.socialnotifications.chat.model.ChatMessage;
import org.springframework.stereotype.Component;

/**
 * Plugs the live layer into the send path: a message that is in the room reaches the sessions of this
 * replica and, through Redis, the other replicas.
 *
 * <p>The send path calls it once the transaction committed, so the row is already there when another
 * replica reads it from its own database. It is only ever called for a message that may enter the room:
 * a blocked or pending one is never announced. {@code blocked()} is not used here, it is reserved for
 * retracting something already shown when a deferred moderation decides.</p>
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public final class LiveMessageFanout implements MessageFanout {

    /** The live layer. */
    private final ChatFanout fanout;

    /**
     * Creates the fan-out.
     *
     * @param chatFanout the live layer.
     */
    public LiveMessageFanout(final ChatFanout chatFanout) {
        this.fanout = chatFanout;
    }

    @Override
    public void delivered(final ChatMessage message) {
        fanout.onMessageStored(new ChatMessageStored(message.getChannelId(), message.getId(),
                message.getAuthorId(), message.visibleContent(), message.getCreatedAt(), message.getParentMessageId(),
                message.getReplyType().name(), message.getAuthorRole(), message.getAuthorType(),
                message.isBroadcast()));
    }
}
