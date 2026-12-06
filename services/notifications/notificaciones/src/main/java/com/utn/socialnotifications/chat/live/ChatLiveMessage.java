package com.utn.socialnotifications.chat.live;

import com.utn.socialnotifications.chat.dto.ChatCitation;
import com.utn.socialnotifications.chat.model.AuthorRole;
import com.utn.socialnotifications.chat.model.AuthorType;
import com.utn.socialnotifications.chat.model.ReplyReference;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * What a connected client receives when a message reaches its room.
 *
 * <p>Separate from {@code ChatMessageDto}, which is the body of the REST send and its answer: this
 * one carries what a socket needs and that one does not have. The identifier is the point. Without
 * it a client cannot tell a message it already has from a new one, and cannot say how far it got
 * when it reconnects, which is what {@code x-last-ack-id} asks for.</p>
 *
 * <p>There is no {@code blocked} flag because a blocked message is never delivered: whoever wrote
 * it is told by the answer to their own send.</p>
 *
 * @param messageId message identifier, what the client acknowledges and deduplicates by.
 * @param channelId channel the message belongs to.
 * @param authorId who wrote it.
 * @param body message text.
 * @param createdAt when it was stored, for ordering on the client.
 * @param mentions members of the group the message mentions (HU3/16), so the client marks them as it
 *                 arrives; empty when it mentions nobody.
 * @param replyTo the message it answers, with who wrote it and its first words (HU3/22); null when it
 *                answers nothing.
 * @param authorRole role the author held when writing, or null for legacy callers.
 * @param authorType whether a person or the agent wrote it, or null for legacy callers.
 * @param citations RAG citations attached to a generated answer; empty for ordinary messages.
 * @param broadcast true when a teacher broadcast delivered the message, so the client can mark it.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.UnusedAssignment", "checkstyle:ParameterNumber", "checkstyle:HiddenField"})
public record ChatLiveMessage(UUID messageId, UUID channelId, UUID authorId, String body, Instant createdAt,
                              List<UUID> mentions, ReplyReference replyTo, AuthorRole authorRole,
                              AuthorType authorType, List<ChatCitation> citations, boolean broadcast) {

    /**
     * Keeps the lists immutable and never null.
     *
     * @param messageId message identifier.
     * @param channelId channel the message belongs to.
     * @param authorId who wrote it.
     * @param body message text.
     * @param createdAt when it was stored.
     * @param mentions people mentioned.
     * @param replyTo the message it answers, or null.
     * @param authorRole role the author held when writing, or null.
     * @param authorType whether a person or the agent wrote it, or null.
     * @param citations RAG citations attached to the answer.
     * @param broadcast whether a teacher broadcast delivered the message.
     */
    public ChatLiveMessage {
        mentions = mentions == null ? List.of() : List.copyOf(mentions);
        citations = citations == null ? List.of() : List.copyOf(citations);
    }

    /** Backward-compatible constructor for a message that no broadcast delivered. */
    @SuppressWarnings("checkstyle:ParameterNumber")
    public ChatLiveMessage(final UUID message, final UUID channel, final UUID author, final String text,
                           final Instant created, final List<UUID> mentioned, final ReplyReference reply,
                           final AuthorRole role, final AuthorType kind, final List<ChatCitation> citations) {
        this(message, channel, author, text, created, mentioned, reply, role, kind, citations, false);
    }

    /** Backward-compatible constructor for clients that do not send author metadata. */
    public ChatLiveMessage(final UUID message, final UUID channel, final UUID author, final String text,
                           final Instant created, final List<UUID> mentioned, final ReplyReference reply) {
        this(message, channel, author, text, created, mentioned, reply, null, null, List.of());
    }

    /** Backward-compatible constructor with author metadata and no citations. */
    @SuppressWarnings("checkstyle:ParameterNumber")
    public ChatLiveMessage(final UUID message, final UUID channel, final UUID author, final String text,
                           final Instant created, final List<UUID> mentioned, final ReplyReference reply,
                           final AuthorRole role) {
        this(message, channel, author, text, created, mentioned, reply, role, null, List.of());
    }

    /** Backward-compatible constructor with role and citations but no author type. */
    @SuppressWarnings("checkstyle:ParameterNumber")
    public ChatLiveMessage(final UUID message, final UUID channel, final UUID author, final String text,
                           final Instant created, final List<UUID> mentioned, final ReplyReference reply,
                           final AuthorRole role, final List<ChatCitation> citations) {
        this(message, channel, author, text, created, mentioned, reply, role, null, citations);
    }

    /**
     * A message that mentions nobody.
     *
     * @param message message identifier.
     * @param channel channel the message belongs to.
     * @param author who wrote it.
     * @param text message text.
     * @param created when it was stored.
     */
    public ChatLiveMessage(final UUID message, final UUID channel, final UUID author, final String text,
                           final Instant created) {
        this(message, channel, author, text, created, List.of(), null, null, null, List.of());
    }

    /**
     * A message that answers nothing.
     *
     * @param message message identifier.
     * @param channel channel the message belongs to.
     * @param author who wrote it.
     * @param text message text.
     * @param created when it was stored.
     * @param mentioned people mentioned.
     */
    public ChatLiveMessage(final UUID message, final UUID channel, final UUID author, final String text,
                           final Instant created, final List<UUID> mentioned) {
        this(message, channel, author, text, created, mentioned, null, null, null, List.of());
    }
}
