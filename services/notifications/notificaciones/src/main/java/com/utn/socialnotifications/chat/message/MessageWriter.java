package com.utn.socialnotifications.chat.message;

import com.utn.socialnotifications.chat.live.ChatUnreadCounterService;
import com.utn.socialnotifications.chat.model.AuthorRole;
import com.utn.socialnotifications.chat.model.ChatChannel;
import com.utn.socialnotifications.chat.model.ChatChannelMember;
import com.utn.socialnotifications.chat.model.ChatMessage;
import com.utn.socialnotifications.chat.model.ModerationStatus;
import com.utn.socialnotifications.chat.model.ReplyType;
import com.utn.socialnotifications.chat.model.RetentionClass;
import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import com.utn.socialnotifications.chat.repository.ChatMessageRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Stores one message. The role of the author is the role of the member in that channel, never
 * something the request says.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class MessageWriter {

    /** Members of the channels. */
    private final ChatChannelMemberRepository members;

    /** Message storage. */
    private final ChatMessageRepository messages;

    /** Receipts and the live unread badge, written with the message. */
    private final ChatUnreadCounterService unread;

    /** Clock for a delivery that happens after the message was stored. */
    private final Clock clock;

    /** Channels, read to classify each message for retention. */
    private final ChatChannelRepository channels;

    /**
     * Creates the writer with all dependencies.
     *
     * @param memberRepository members of the channels.
     * @param messageRepository message storage.
     * @param unreadCounters receipts and the live unread badge.
     * @param timeClock clock.
     * @param channelRepository channels repository.
     */
    @Autowired
    public MessageWriter(final ChatChannelMemberRepository memberRepository,
                         final ChatMessageRepository messageRepository,
                         final ChatUnreadCounterService unreadCounters,
                         final Clock timeClock,
                         final ChatChannelRepository channelRepository) {
        this.members = memberRepository;
        this.messages = messageRepository;
        this.unread = unreadCounters;
        this.clock = timeClock;
        this.channels = channelRepository;
    }

    /**
     * Finds the message this author already sent to the channel under the identifier the client chose.
     *
     * @param channelId channel it belongs to.
     * @param authorId author.
     * @param clientMessageId identifier the client generated.
     * @return the message already stored, if any.
     */
    public Optional<ChatMessage> findReplay(final UUID channelId, final UUID authorId,
                                             final String clientMessageId) {
        return messages.findByChannelIdAndAuthorIdAndClientMessageId(channelId, authorId, clientMessageId);
    }

    /**
     * Finds a stored message by id.
     *
     * @param messageId message identifier.
     * @return the stored message, if any.
     */
    public Optional<ChatMessage> findById(final UUID messageId) {
        return messages.findById(messageId);
    }

    /**
     * Stores the message. A thread reply that enters the room is counted on the message it answers; one
     * that is pending or blocked is not, because the room does not see it.
     *
     * @param message what to store.
     * @return the stored message.
     * @throws SendDeniedException when the author is not an active member of the channel.
     */
    public ChatMessage write(final NewMessage message) {
        ChatChannelMember author = members
                .findByChannelIdAndUserIdAndLeftAtIsNull(message.channelId(), message.authorId())
                .orElseThrow(() -> new SendDeniedException(DenialReason.NOT_A_MEMBER));
        AuthorRole role = AuthorRole.from(author.getMemberRole());
        RetentionClass retentionClass = message.retentionClass() != null
                ? message.retentionClass()
                : resolveRetentionClass(message.channelId(), role);
        ChatMessage.Builder builder = ChatMessage.builder()
                .id(message.id())
                .channelId(message.channelId())
                .author(message.authorId(), role)
                .content(message.content())
                .moderationStatus(message.status())
                .retentionClass(retentionClass)
                .invocationId(message.invocationId())
                .broadcastId(message.broadcastId())
                .createdAt(message.createdAt())
                .clientMessageId(message.clientMessageId());
        if (message.status() == ModerationStatus.ALLOWED) {
            builder.publishedAt(message.createdAt());
        }
        if (message.parentMessageId() != null) {
            builder.replyTo(message.parentMessageId(), message.replyType());
        }
        ChatMessage stored = messages.saveAndFlush(builder.build());
        countOnTheRoot(stored);
        recordDelivery(stored, message.createdAt());
        return stored;
    }

    /**
     * Resolves retention class based on author role and channel room kind.
     *
     * @param channelId channel identifier.
     * @param authorRole author role.
     * @return resolved retention class.
     */
    final RetentionClass resolveRetentionClass(final UUID channelId, final AuthorRole authorRole) {
        if (authorRole == AuthorRole.AGENT) {
            return RetentionClass.AI;
        }
        return channels.findById(channelId)
                .map(ChatChannel::getRoomKind)
                .map(kind -> switch (kind) {
                    case STUDENT_PAIR, GROUP -> RetentionClass.SOCIAL;
                    // DIRECT and friend groups are bound to no course, so no course purge reaches them.
                    case STUDENT_TEACHER, STAFF, ADMIN_DIRECT, DIRECT, FRIEND_GROUP -> RetentionClass.ACADEMIC;
                })
                // A channel that cannot be found is never classified SOCIAL: only SOCIAL rows are purged.
                .orElse(RetentionClass.ACADEMIC);
    }

    /**
     * Persists an existing message after its moderation state changed.
     *
     * @param message existing message.
     * @return persisted message.
     */
    public ChatMessage saveAndFlush(final ChatMessage message) {
        ChatMessage stored = messages.saveAndFlush(message);
        recordDelivery(stored, clock.instant());
        return stored;
    }

    /**
     * Persists an agent message without requiring the synthetic agent to be a channel member.
     *
     * @param message agent message to persist.
     * @return persisted message.
     */
    public ChatMessage saveAgentAndFlush(final ChatMessage message) {
        ChatMessage stored = messages.saveAndFlush(message);
        countOnTheRoot(stored);
        recordDelivery(stored, clock.instant());
        return stored;
    }

    /**
     * Opens receipts for a message the room can see. A blocked or pending one has nobody to tell.
     *
     * @param stored persisted message.
     * @param deliveredAt when it reached the other members.
     */
    private void recordDelivery(final ChatMessage stored, final Instant deliveredAt) {
        if (!stored.isHiddenFromRoom()) {
            unread.onMessageDelivered(stored, deliveredAt);
        }
    }

    private void countOnTheRoot(final ChatMessage stored) {
        if (stored.getReplyType() != ReplyType.THREAD_REPLY || stored.isHiddenFromRoom()) {
            return;
        }
        messages.findById(stored.getParentMessageId()).ifPresent(root -> {
            root.addThreadReply();
            messages.save(root);
        });
    }
}
