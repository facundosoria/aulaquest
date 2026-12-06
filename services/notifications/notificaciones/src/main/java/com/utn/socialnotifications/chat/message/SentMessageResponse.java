package com.utn.socialnotifications.chat.message;

import com.utn.socialnotifications.chat.model.ChatMessage;
import java.time.Instant;
import java.util.UUID;

/**
 * Response of a send request. It carries no moderation internals.
 *
 * @param id message identifier.
 * @param channelId channel it belongs to.
 * @param senderId author.
 * @param content text.
 * @param createdAt storage time.
 * @param parentMessageId message it answers, or null.
 * @param replyType how it relates to the parent: DIRECT, THREAD_REPLY or QUOTE.
 */
@SuppressWarnings("PMD.CommentSize")
public record SentMessageResponse(UUID id, UUID channelId, UUID senderId, String content, Instant createdAt,
                                  UUID parentMessageId, String replyType) {

    /**
     * Maps a stored message.
     *
     * @param message stored message.
     * @return response body.
     */
    public static SentMessageResponse of(final ChatMessage message) {
        return new SentMessageResponse(
                message.getId(), message.getChannelId(), message.getAuthorId(), message.getContent(),
                message.getCreatedAt(), message.getParentMessageId(), message.getReplyType().name());
    }
}
