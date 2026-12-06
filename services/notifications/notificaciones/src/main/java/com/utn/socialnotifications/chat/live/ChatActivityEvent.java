package com.utn.socialnotifications.chat.live;

import java.time.Instant;
import java.util.UUID;

/**
 * Tells a person that a message entered one of their channels, on the queue
 * {@code /user/queue/chat-activity} of the global connection.
 *
 * <p>It carries no text and no counter on purpose: the unread counters stay in one place, and the
 * client asks for them again when this arrives. That is what keeps the event from being a second
 * source of truth that could disagree with the first.</p>
 *
 * @param channelId channel the message belongs to.
 * @param messageId message identifier.
 * @param authorId author identifier.
 * @param createdAt when it was stored.
 */
@SuppressWarnings("PMD.CommentSize")
public record ChatActivityEvent(UUID channelId, UUID messageId, UUID authorId, Instant createdAt) {
}
