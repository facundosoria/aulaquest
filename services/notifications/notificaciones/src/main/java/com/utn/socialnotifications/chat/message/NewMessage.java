package com.utn.socialnotifications.chat.message;

import com.utn.socialnotifications.chat.model.ModerationStatus;
import com.utn.socialnotifications.chat.model.ReplyType;
import com.utn.socialnotifications.chat.model.RetentionClass;
import java.time.Instant;
import java.util.UUID;

/**
 * Everything the store needs to write one message. The author role is not here on purpose: it is read
 * from the membership, never from the request.
 *
 * @param id identifier of the message, generated before moderation.
 * @param channelId channel it belongs to.
 * @param authorId author, resolved from the gateway identity.
 * @param content text.
 * @param status moderation outcome.
 * @param createdAt storage time.
 * @param clientMessageId identifier the client generated, or null.
 * @param parentMessageId message it answers, or null.
 * @param replyType how it relates to the parent; DIRECT when there is none.
 * @param invocationId identifier of the agent invocation unit, or null (HU 5/4 - T01).
 * @param retentionClass explicit retention classification override, or null to derive from channel/role.
 * @param broadcastId campaign of the teacher broadcast that delivers the message, or null.
 */
@SuppressWarnings("PMD.CommentSize")
public record NewMessage(UUID id, UUID channelId, UUID authorId, String content, ModerationStatus status,
                         Instant createdAt, String clientMessageId, UUID parentMessageId, ReplyType replyType,
                         UUID invocationId, RetentionClass retentionClass, UUID broadcastId) {

    /**
     * A message that is not delivered by a broadcast.
     *
     * @param id identifier of the message.
     * @param channelId channel it belongs to.
     * @param authorId author.
     * @param content text.
     * @param status moderation outcome.
     * @param createdAt storage time.
     * @param clientMessageId client message id.
     * @param parentMessageId parent message id.
     * @param replyType reply type.
     * @param invocationId agent invocation identifier, or null.
     * @param retentionClass retention override, or null.
     */
    public NewMessage(final UUID id, final UUID channelId, final UUID authorId, final String content,
                      final ModerationStatus status, final Instant createdAt, final String clientMessageId,
                      final UUID parentMessageId, final ReplyType replyType, final UUID invocationId,
                      final RetentionClass retentionClass) {
        this(id, channelId, authorId, content, status, createdAt, clientMessageId, parentMessageId, replyType,
                invocationId, retentionClass, null);
    }

    /**
     * Backward-compatible 9-parameter constructor for messages without an agent invocation.
     *
     * @param id identifier of the message.
     * @param channelId channel it belongs to.
     * @param authorId author.
     * @param content text.
     * @param status moderation outcome.
     * @param createdAt storage time.
     * @param clientMessageId client message id.
     * @param parentMessageId parent message id.
     * @param replyType reply type.
     */
    public NewMessage(final UUID id, final UUID channelId, final UUID authorId, final String content,
                      final ModerationStatus status, final Instant createdAt, final String clientMessageId,
                      final UUID parentMessageId, final ReplyType replyType) {
        this(id, channelId, authorId, content, status, createdAt, clientMessageId, parentMessageId, replyType, null, null);
    }

    /**
     * A message that answers nothing and carries no client identifier.
     *
     * @param id identifier of the message.
     * @param channelId channel it belongs to.
     * @param authorId author.
     * @param content text.
     * @param status moderation outcome.
     * @param createdAt storage time.
     * @return the message to write.
     */
    public static NewMessage direct(final UUID id, final UUID channelId, final UUID authorId, final String content,
                                    final ModerationStatus status, final Instant createdAt) {
        return new NewMessage(id, channelId, authorId, content, status, createdAt, null, null, ReplyType.DIRECT, null, null);
    }
}
