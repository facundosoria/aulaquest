package com.utn.socialnotifications.chat.live;

import java.time.Instant;
import java.util.UUID;
import com.utn.socialnotifications.chat.model.AuthorRole;
import com.utn.socialnotifications.chat.model.AuthorType;

/**
 * A message that is in the database and may be shown in its room.
 *
 * <p>Published by the send path and consumed after the transaction
 * commits, which is what keeps a message that rolled back from being
 * delivered, and keeps another replica from looking for a row that is
 * not there yet.</p>
 *
 * @param channelId channel the message belongs to.
 * @param messageId message identifier.
 * @param authorId author identifier.
 * @param createdAt when it was stored.
 * @param body message text, for the sessions of this replica only.
 * @param parentMessageId message it answers, or null (HU3/22).
 * @param replyType how it relates to the parent, or null when it answers nothing.
 * @param authorRole role the author held when writing, or null for legacy callers.
 * @param authorType whether a person or the agent wrote it, or null for legacy callers.
 * @param broadcast whether a teacher broadcast delivered the message.
 */
@SuppressWarnings({"PMD.CommentSize", "checkstyle:ParameterNumber"})
public record ChatMessageStored(UUID channelId, UUID messageId, UUID authorId, String body, Instant createdAt,
                                UUID parentMessageId, String replyType, AuthorRole authorRole,
                                AuthorType authorType, boolean broadcast) {

    /** Backward-compatible constructor for a message that no broadcast delivered. */
    public ChatMessageStored(final UUID channel, final UUID message, final UUID author, final String text,
                             final Instant created, final UUID parent, final String type,
                             final AuthorRole role, final AuthorType kind) {
        this(channel, message, author, text, created, parent, type, role, kind, false);
    }

    /** Backward-compatible constructor for non-agent live messages. */
    public ChatMessageStored(final UUID channel, final UUID message, final UUID author, final String text,
                             final Instant created, final UUID parent, final String type) {
        this(channel, message, author, text, created, parent, type, null, null);
    }

    /** Backward-compatible constructor with role but no author type. */
    public ChatMessageStored(final UUID channel, final UUID message, final UUID author, final String text,
                             final Instant created, final UUID parent, final String type,
                             final AuthorRole role) {
        this(channel, message, author, text, created, parent, type, role, null);
    }

    /**
     * A message that answers nothing.
     *
     * @param channel channel the message belongs to.
     * @param message message identifier.
     * @param author author identifier.
     * @param text message text.
     * @param created when it was stored.
     */
    public ChatMessageStored(final UUID channel, final UUID message, final UUID author, final String text,
                             final Instant created) {
        this(channel, message, author, text, created, null, null, null, null);
    }
}
