package com.utn.socialnotifications.chat.message.thread;

import com.utn.socialnotifications.chat.model.AuthorRole;
import java.time.Instant;
import java.util.UUID;

/**
 * One message of the thread, as moderation sees it.
 *
 * @param id identifier of the message.
 * @param authorId who wrote it.
 * @param authorRole role of the author in the channel.
 * @param content the text.
 * @param createdAt when it was stored.
 */
@SuppressWarnings("PMD.CommentSize")
public record ContextMessage(UUID id, UUID authorId, AuthorRole authorRole, String content, Instant createdAt) {
}
