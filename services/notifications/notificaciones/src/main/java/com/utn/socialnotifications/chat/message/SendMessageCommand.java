package com.utn.socialnotifications.chat.message;

import java.util.List;
import java.util.UUID;

/**
 * One send attempt.
 *
 * @param channelId destination channel.
 * @param senderId who sends. The caller the gateway vouches for, never something in the body.
 * @param content message text.
 * @param clientMessageId identifier the client generated for this message, so a retry is recognised.
 *                        Absent or blank means the send cannot be recognised as a retry.
 * @param parentMessageId message this one answers, or null.
 * @param replyType name of how it relates to the parent ({@code THREAD_REPLY} or {@code QUOTE}); absent
 *                  means a thread reply when there is a parent and a direct message when there is not.
 * @param mentions people the sender picked to mention (HU3/16); never null. Only members of an active
 *                 course group are kept, see {@link MentionStage}.
 * @param broadcastId campaign of the teacher broadcast that sends this message, or null for a message
 *                    typed in the room.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.UnusedAssignment"})
public record SendMessageCommand(UUID channelId, UUID senderId, String content, String clientMessageId,
                                 UUID parentMessageId, String replyType, List<UUID> mentions,
                                 UUID broadcastId) {

    /**
     * Keeps the list of mentions immutable and never null.
     *
     * @param channelId destination channel.
     * @param senderId who sends.
     * @param content message text.
     * @param clientMessageId identifier the client generated.
     * @param parentMessageId message this one answers.
     * @param replyType how it relates to the parent.
     * @param mentions people mentioned.
     * @param broadcastId broadcast campaign, or null.
     */
    public SendMessageCommand {
        mentions = mentions == null ? List.of() : List.copyOf(mentions);
    }

    /**
     * A send typed in the room, not delivered by a broadcast.
     *
     * @param channel destination channel.
     * @param sender who sends.
     * @param text message text.
     * @param clientId identifier the client generated, or null.
     * @param parent message this one answers, or null.
     * @param reply how it relates to the parent, or null.
     * @param mentioned people mentioned.
     */
    public SendMessageCommand(final UUID channel, final UUID sender, final String text, final String clientId,
                              final UUID parent, final String reply, final List<UUID> mentioned) {
        this(channel, sender, text, clientId, parent, reply, mentioned, null);
    }

    /**
     * A send that mentions nobody.
     *
     * @param channel destination channel.
     * @param sender who sends.
     * @param text message text.
     * @param clientId identifier the client generated, or null.
     * @param parent message this one answers, or null.
     * @param reply how it relates to the parent, or null.
     */
    public SendMessageCommand(final UUID channel, final UUID sender, final String text, final String clientId,
                              final UUID parent, final String reply) {
        this(channel, sender, text, clientId, parent, reply, List.of());
    }

    /**
     * A send that answers nothing.
     *
     * @param channel destination channel.
     * @param sender who sends.
     * @param text message text.
     * @param clientId identifier the client generated, or null.
     */
    public SendMessageCommand(final UUID channel, final UUID sender, final String text, final String clientId) {
        this(channel, sender, text, clientId, null, null);
    }

    /**
     * A send that the client will not retry under an identifier and that answers nothing.
     *
     * @param channel destination channel.
     * @param sender who sends.
     * @param text message text.
     */
    public SendMessageCommand(final UUID channel, final UUID sender, final String text) {
        this(channel, sender, text, null, null, null);
    }
}
