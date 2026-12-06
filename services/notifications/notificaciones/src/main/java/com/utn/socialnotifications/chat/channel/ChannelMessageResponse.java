package com.utn.socialnotifications.chat.channel;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.utn.socialnotifications.chat.audio.AudioAttachmentResponse;
import com.utn.socialnotifications.chat.dto.ChatCitation;
import com.utn.socialnotifications.chat.model.AuthorRole;
import com.utn.socialnotifications.chat.model.AuthorType;
import com.utn.socialnotifications.chat.model.ReplyReference;
import com.utn.socialnotifications.chat.poll.ChatPollResponse;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * One message of a channel history page (HU3/1, T06; HU 5/4, T02).
 *
 * @param id message identifier.
 * @param authorId author identifier.
 * @param authorRole role the author held when writing.
 * @param authorType whether a person or the agent wrote it.
 * @param content message text.
 * @param createdAt creation timestamp.
 * @param mentions members of the group the message mentions (HU3/16); empty when it mentions nobody.
 * @param retentionUntil retention expiration timestamp for retained messages (HU 5/4 - T02, RF-IA-02).
 * @param replyTo the message it answers, with who wrote it and its first words (HU3/22); null when it answers
 *                nothing.
 * @param citations RAG citations attached to a generated answer; empty for ordinary messages.
 * @param kind message kind: TEXT, POLL or AUDIO.
 * @param poll poll snapshot when the message carries a poll; null otherwise.
 * @param audio audio attachment when the message is a voice note; null otherwise.
 * @param broadcast true when a teacher broadcast delivered the message, so the client can mark it.
 * @param moderation {@code PENDING} when a report put the published line in review, {@code BLOCKED} when it
 *                   was taken down; null for a line that stands. {@code content} already carries the matching copy.
 * @param reported true when the caller reported this message, so the client can mark it after a reload.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.UnusedAssignment", "checkstyle:HiddenField",
        "checkstyle:ParameterNumber"})
public record ChannelMessageResponse(
        UUID id,
        UUID authorId,
        AuthorRole authorRole,
        AuthorType authorType,
        String content,
        Instant createdAt,
        List<UUID> mentions,
        @JsonProperty("retention_until")
        Instant retentionUntil,
        ReplyReference replyTo,
        List<ChatCitation> citations,
        String kind,
        ChatPollResponse poll,
        AudioAttachmentResponse audio,
        boolean broadcast,
        String moderation,
        boolean reported) {

    /** Kind of an ordinary text message. */
    private static final String TEXT_KIND = "TEXT";

    /**
     * Keeps the lists immutable and never null.
     *
     * @param id message identifier.
     * @param authorId author identifier.
     * @param authorRole role the author held when writing.
     * @param authorType whether a person or the agent wrote it.
     * @param content message text.
     * @param createdAt creation timestamp.
     * @param mentions people mentioned.
     * @param retentionUntil retention expiration timestamp.
     * @param replyTo the message it answers, or null.
     * @param citations RAG citations attached to the answer.
     * @param kind message kind.
     * @param poll poll snapshot, or null.
     * @param audio voice note, or null.
     * @param broadcast whether a teacher broadcast delivered the message.
     * @param moderation review or takedown state of a published line, or null.
     * @param reported whether the caller reported the message.
     */
    public ChannelMessageResponse {
        mentions = mentions == null ? List.of() : List.copyOf(mentions);
        citations = citations == null ? List.of() : List.copyOf(citations);
    }

    /** Constructor for a line with its broadcast mark and no report or moderation state. */
    @SuppressWarnings("checkstyle:ParameterNumber")
    public ChannelMessageResponse(final UUID messageId, final UUID author, final AuthorRole role,
                                  final AuthorType type, final String text, final Instant created,
                                  final List<UUID> mentionedUsers, final Instant until, final ReplyReference reply,
                                  final List<ChatCitation> cited, final String messageKind,
                                  final ChatPollResponse pollSnapshot, final AudioAttachmentResponse voice,
                                  final boolean broadcastMark) {
        this(messageId, author, role, type, text, created, mentionedUsers, until, reply, cited, messageKind,
                pollSnapshot, voice, broadcastMark, null, false);
    }

    /** Backward-compatible constructor for a message that no broadcast delivered. */
    @SuppressWarnings("checkstyle:ParameterNumber")
    public ChannelMessageResponse(final UUID messageId, final UUID author, final AuthorRole role,
                                  final AuthorType type, final String text, final Instant created,
                                  final List<UUID> mentionedUsers, final Instant until, final ReplyReference reply,
                                  final List<ChatCitation> cited, final String messageKind,
                                  final ChatPollResponse pollSnapshot, final AudioAttachmentResponse voice) {
        this(messageId, author, role, type, text, created, mentionedUsers, until, reply, cited, messageKind,
                pollSnapshot, voice, false);
    }

    /**
     * A text message that answers nothing and has no type metadata.
     *
     * @param messageId message identifier.
     * @param author author identifier.
     * @param role role the author held when writing.
     * @param text message text.
     * @param created creation timestamp.
     * @param mentionedUsers people mentioned.
     * @param until retention expiration timestamp.
     */
    public ChannelMessageResponse(final UUID messageId, final UUID author, final AuthorRole role,
                                  final String text, final Instant created, final List<UUID> mentionedUsers,
                                  final Instant until) {
        this(messageId, author, role, null, text, created, mentionedUsers, until, null, List.of(),
                TEXT_KIND, null, null);
    }

    /** Backward-compatible constructor with a reply and no citations. */
    @SuppressWarnings("checkstyle:ParameterNumber")
    public ChannelMessageResponse(final UUID messageId, final UUID author, final AuthorRole role,
                                  final String text, final Instant created, final List<UUID> mentionedUsers,
                                  final Instant until, final ReplyReference reply) {
        this(messageId, author, role, null, text, created, mentionedUsers, until, reply, List.of(),
                TEXT_KIND, null, null);
    }

    /**
     * Constructs a response without retention expiration.
     *
     * @param messageId message identifier.
     * @param author author identifier.
     * @param role role the author held when writing.
     * @param text message text.
     * @param created creation timestamp.
     * @param mentionedUsers people mentioned.
     */
    public ChannelMessageResponse(final UUID messageId, final UUID author, final AuthorRole role,
                                  final String text, final Instant created, final List<UUID> mentionedUsers) {
        this(messageId, author, role, null, text, created, mentionedUsers, null, null, List.of(),
                TEXT_KIND, null, null);
    }

    /**
     * A text message that mentions nobody and has no retention expiration.
     *
     * @param messageId message identifier.
     * @param author author identifier.
     * @param role role the author held when writing.
     * @param text message text.
     * @param created creation timestamp.
     */
    public ChannelMessageResponse(final UUID messageId, final UUID author, final AuthorRole role, final String text,
                                  final Instant created) {
        this(messageId, author, role, null, text, created, List.of(), null, null, List.of(),
                TEXT_KIND, null, null);
    }
}
