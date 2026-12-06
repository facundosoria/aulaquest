package com.utn.socialnotifications.chat.support;

import com.utn.socialnotifications.chat.conversation.ArchiveEffect;
import com.utn.socialnotifications.chat.conversation.DirectPlan;
import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.conversation.RoomAccess;
import com.utn.socialnotifications.chat.conversation.RoomKind;
import com.utn.socialnotifications.chat.model.AuthorRole;
import com.utn.socialnotifications.chat.model.ChatChannel;
import com.utn.socialnotifications.chat.model.ChatChannelMember;
import com.utn.socialnotifications.chat.model.ChatMessage;
import com.utn.socialnotifications.chat.model.ModerationStatus;
import com.utn.socialnotifications.support.Organizations;
import java.time.Instant;
import java.util.UUID;

/**
 * Channels and messages for tests, so a change to the model does not have to be repeated in every
 * test that needs a row.
 */
public final class ChatFixtures {

    private ChatFixtures() {
        // Utility class.
    }

    /**
     * A writable support channel with no course, which is the simplest channel that can hold
     * messages.
     *
     * @param channelId channel identifier.
     * @param name display name.
     * @return the channel.
     */
    public static ChatChannel channel(final UUID channelId, final String name) {
        final DirectPlan plan = new DirectPlan(RoomKind.STAFF, null, RoomAccess.OPEN,
                ArchiveEffect.UNTOUCHED, false, false, false);
        return ChatChannel.fromPlan(channelId, name, plan, "test-" + channelId, Instant.now(), Organizations.ORG_A);
    }

    /**
     * A writable course group channel.
     *
     * @param channelId channel identifier.
     * @param name display name.
     * @param courseId course the channel belongs to.
     * @return the channel.
     */
    public static ChatChannel courseChannel(final UUID channelId, final String name, final UUID courseId) {
        final DirectPlan plan = new DirectPlan(RoomKind.GROUP, courseId, RoomAccess.OPEN,
                ArchiveEffect.UNTOUCHED, true, true, true);
        return ChatChannel.fromPlan(channelId, name, plan, "test-group-" + courseId, Instant.now(), Organizations.ORG_A);
    }

    /**
     * A message written by a student, already carrying its moderation verdict.
     *
     * @param messageId message identifier.
     * @param channelId channel identifier.
     * @param authorId author identifier.
     * @param content message text.
     * @param blocked true when moderation blocked it.
     * @param createdAt creation timestamp.
     * @return the message.
     */
    public static ChatMessage message(final UUID messageId, final UUID channelId, final UUID authorId,
                                      final String content, final boolean blocked, final Instant createdAt) {
        return message(messageId, channelId, authorId, content, blocked, createdAt, false);
    }

    /**
     * A message written by a student, with its retention flag set explicitly.
     *
     * @param messageId message identifier.
     * @param channelId channel identifier.
     * @param authorId author identifier.
     * @param content message text.
     * @param blocked true when moderation blocked it.
     * @param createdAt creation timestamp.
     * @param retained true to protect it from purges.
     * @return the message.
     */
    public static ChatMessage message(final UUID messageId, final UUID channelId, final UUID authorId,
                                      final String content, final boolean blocked, final Instant createdAt,
                                      final boolean retained) {
        return ChatMessage.builder()
                .id(messageId)
                .channelId(channelId)
                .author(authorId, AuthorRole.STUDENT)
                .content(content)
                .moderationStatus(blocked ? ModerationStatus.BLOCKED : ModerationStatus.ALLOWED)
                .retained(retained)
                .createdAt(createdAt)
                .build();
    }

    /**
     * An active membership, with the role a student holds.
     *
     * @param channelId channel identifier.
     * @param userId user identifier.
     * @return the membership.
     */
    public static ChatChannelMember member(final UUID channelId, final UUID userId) {
        return new ChatChannelMember(UUID.randomUUID(), channelId, userId,
                ParticipantRole.STUDENT, Instant.now());
    }
}
