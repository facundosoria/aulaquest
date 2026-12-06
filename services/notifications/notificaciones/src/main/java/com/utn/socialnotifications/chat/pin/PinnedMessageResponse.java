package com.utn.socialnotifications.chat.pin;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.utn.socialnotifications.chat.model.AuthorRole;
import com.utn.socialnotifications.chat.model.AuthorType;
import com.utn.socialnotifications.chat.model.ChatMessage;
import java.time.Instant;
import java.util.UUID;

/**
 * One pinned message shown in a channel.
 *
 * @param id message identifier.
 * @param authorId author identifier.
 * @param authorRole role the author held when writing.
 * @param authorType whether a person or the agent wrote it.
 * @param content message text.
 * @param createdAt creation timestamp.
 * @param kind message kind: TEXT, POLL or AUDIO.
 */
@SuppressWarnings("PMD.CommentSize")
public record PinnedMessageResponse(
        @JsonProperty("id") UUID id,
        @JsonProperty("author_id") UUID authorId,
        @JsonProperty("author_role") AuthorRole authorRole,
        @JsonProperty("author_type") AuthorType authorType,
        @JsonProperty("content") String content,
        @JsonProperty("created_at") Instant createdAt,
        @JsonProperty("kind") String kind) {

    /**
     * Maps a message.
     *
     * @param message stored message.
     * @return pinned row.
     */
    public static PinnedMessageResponse of(final ChatMessage message) {
        return of(message, "TEXT");
    }

    /**
     * Maps a message with an explicit kind.
     *
     * @param message stored message.
     * @param kind TEXT, POLL or AUDIO.
     * @return pinned row.
     */
    public static PinnedMessageResponse of(final ChatMessage message, final String kind) {
        return new PinnedMessageResponse(message.getId(), message.getAuthorId(), message.getAuthorRole(),
                message.getAuthorType(), message.visibleContent(), message.getCreatedAt(), kind);
    }
}
