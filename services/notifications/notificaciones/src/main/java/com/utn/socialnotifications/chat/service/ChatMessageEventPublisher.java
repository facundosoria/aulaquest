package com.utn.socialnotifications.chat.service;

import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.dto.ChatMessageEventPayload;
import com.utn.socialnotifications.chat.dto.EventEnvelope;
import com.utn.socialnotifications.chat.metrics.ChatNotificationMetrics;
import com.utn.socialnotifications.chat.model.AuthorType;
import com.utn.socialnotifications.chat.model.ChannelType;
import com.utn.socialnotifications.chat.model.ChatChannel;
import com.utn.socialnotifications.chat.model.ChatChannelMember;
import com.utn.socialnotifications.chat.model.ChatMessage;
import com.utn.socialnotifications.chat.model.ModerationStatus;
import com.utn.socialnotifications.chat.mute.repository.ChatChannelMuteRepository;
import com.utn.socialnotifications.chat.outbox.ChatOutboxWriter;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import com.utn.socialnotifications.chat.repository.ChatMessageMentionRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Publishes one chat message event per recipient.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public final class ChatMessageEventPublisher {

    /** Event type consumed by notifications. */
    public static final String EVENT_TYPE = "CHAT_MESSAGE_SENT";

    /** Approved moderation status. */
    public static final String STATUS_APPROVED = "APPROVED";

    /** Blocked moderation status. */
    public static final String STATUS_BLOCKED = "BLOCKED";

    /** Producer name used in the envelope. */
    private static final String PRODUCER = "tema-11-chat";

    /** Aggregate type stored in the outbox. */
    private static final String AGGREGATE_TYPE = "chat_message";

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(ChatMessageEventPublisher.class);

    /** Room memberships. */
    private final ChatChannelMemberRepository membershipRepository;

    /** Stored channels. */
    private final ChatChannelRepository channelRepository;

    /** Per-channel presence. */
    private final PresencePort presencePort;

    /** Per-user mute preferences. */
    private final ChatChannelMuteRepository muteRepository;

    /** Unread grouping windows. */
    private final UnreadWindowService window_service;

    /** Durable event writer. */
    private final ChatOutboxWriter outboxWriter;

    /** Notification decision metrics. */
    private final ChatNotificationMetrics metrics;

    /** People each group message mentions, who get the mention bell instead (HU3/16). */
    private final ChatMessageMentionRepository mentionRepository;

    /** Display name used by the bell for messages written by the synthetic agent. */
    private String agentDisplayName = "Agente";

    /** Runs the window bookkeeping in its own new transaction, after the send transaction. */
    private final TransactionTemplate windowTransaction;

    /**
     * Creates the publisher.
     *
     * @param memberships membership repository.
     * @param channels channel repository.
     * @param presence per-channel presence checker.
     * @param mutes per-user mute preferences.
     * @param windows unread notification windows.
     * @param writer durable event writer.
     * @param notificationMetrics notification decision metrics.
     * @param transactionManager transaction manager for the unread-window bookkeeping.
     * @param mentions people each group message mentions.
     */
    public ChatMessageEventPublisher(final ChatChannelMemberRepository memberships,
                                        final ChatChannelRepository channels,
                                        final PresencePort presence,
                                        final ChatChannelMuteRepository mutes,
                                        final UnreadWindowService windows,
                                        final ChatOutboxWriter writer,
                                        final ChatNotificationMetrics notificationMetrics,
                                        final PlatformTransactionManager transactionManager,
                                        final ChatMessageMentionRepository mentions) {
        this.windowTransaction = new TransactionTemplate(
                Objects.requireNonNull(transactionManager, "transactionManager must not be null"));
        this.windowTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.membershipRepository = Objects.requireNonNull(memberships, "memberships must not be null");
        this.channelRepository = Objects.requireNonNull(channels, "channels must not be null");
        this.presencePort = Objects.requireNonNull(presence, "presence must not be null");
        this.muteRepository = Objects.requireNonNull(mutes, "mutes must not be null");
        this.window_service = Objects.requireNonNull(windows, "windows must not be null");
        this.outboxWriter = Objects.requireNonNull(writer, "writer must not be null");
        this.metrics = Objects.requireNonNull(notificationMetrics, "notificationMetrics must not be null");
        this.mentionRepository = Objects.requireNonNull(mentions, "mentions must not be null");
    }

    /**
     * Sets the bell name for generated agent answers.
     *
     * @param displayName configured display name.
     */
    @Value("${app.chat.agent.display-name:Agente}")
    void setAgentDisplayName(final String displayName) {
        if (displayName != null && !displayName.isBlank()) {
            this.agentDisplayName = displayName.trim();
        }
    }

    /**
     * Publishes the persisted message for each recipient in the channel.
     *
     * @param message persisted message.
     */
    public void publish(final ChatMessage message) {
        Objects.requireNonNull(message, "message must not be null");
        if (message.getModerationStatus() != ModerationStatus.ALLOWED) {
            LOGGER.debug("Chat message {} not published because moderation status is {}",
                    message.getId(), message.getModerationStatus());
            return;
        }
        final Optional<ChatChannel> channel = channelRepository.findById(message.getChannelId());
        final ChannelType channelType = channel.map(ChatChannel::getType).orElse(null);
        final UUID courseId = channel.map(ChatChannel::getCourseId).orElse(null);
        final UUID organizationId = channel.map(ChatChannel::getOrganizationId).orElse(null);
        // Read once for the channel: every send walks its members, so asking per member would turn
        // one query into one per recipient (HU3/17, T03).
        final Set<UUID> mutedBy = Set.copyOf(muteRepository.findMutedUserIds(message.getChannelId()));
        final Set<UUID> mentioned = mentionedIn(message, channel);
        final List<UUID> recipients = new ArrayList<>();
        for (ChatChannelMember member : membershipRepository.findByChannelIdAndLeftAtIsNull(message.getChannelId())) {
            final UUID recipientId = member.getUserId();
            if (message.getAuthorId().equals(recipientId)) {
                continue;
            }
            // Admins and gestores have no chat, so no bell event or unread window either.
            if (ParticipantRole.outOfChat(member.getMemberRole())) {
                continue;
            }
            if (isViewing(recipientId, message.getChannelId())) {
                metrics.recordSuppressedByPresence(channelType);
                continue;
            }
            // Silencing drops this person's bell event and unread window, and nothing else. The
            // message is already stored and delivered, the badge counter is written by MessageWriter
            // and never passes through here, and the other members are untouched.
            if (mutedBy.contains(recipientId)) {
                metrics.recordSuppressedByMute(channelType);
                continue;
            }
            // Someone mentioned gets "X te mencionó en ..." from MentionFanout; a second bell for the
            // same message would only repeat it (HU3/16).
            if (mentioned.contains(recipientId)) {
                continue;
            }
            recipients.add(recipientId);
        }
        // The outbox rows are atomic with the message; the unread windows are best effort and never
        // part of the send transaction.
        recipients.forEach(recipientId -> enqueue(message, STATUS_APPROVED, recipientId, channelType, courseId,
                organizationId));
        recordWindowsAfterCommit(message, recipients);
    }

    /**
     * Runs the window bookkeeping once the surrounding transaction committed, or right away when there is
     * none.
     *
     * @param message persisted message.
     * @param recipients users to open or extend an unread window for.
     */
    private void recordWindowsAfterCommit(final ChatMessage message, final List<UUID> recipients) {
        if (recipients.isEmpty()) {
            return;
        }
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    recordWindows(message, recipients);
                }
            });
        } else {
            recordWindows(message, recipients);
        }
    }

    /**
     * Records one window per recipient, each in its own new transaction. The old transaction is still bound
     * to the thread inside afterCommit, so only a REQUIRES_NEW template really starts and commits one. A
     * failure is logged and never reaches the send.
     *
     * @param message persisted message.
     * @param recipients users to open or extend an unread window for.
     */
    private void recordWindows(final ChatMessage message, final List<UUID> recipients) {
        for (UUID recipientId : recipients) {
            try {
                windowTransaction.executeWithoutResult(status -> window_service.record(recipientId, message));
            } catch (RuntimeException ex) {
                LOGGER.warn("Unread window not recorded for user {} in channel {}",
                        recipientId, message.getChannelId(), ex);
            }
        }
    }

    /**
     * People the mention bell already tells about this message. The check on purpose is the same
     * {@link ChatChannel#ringsMentions()} MentionFanout asks: where it rings nobody (a room that closed or
     * is not a course group), dropping the group bell would leave the person mentioned with no bell at all.
     *
     * @param message persisted message.
     * @param channel its channel, when it still exists.
     * @return people mentioned, empty when nobody gets a mention bell.
     */
    private Set<UUID> mentionedIn(final ChatMessage message, final Optional<ChatChannel> channel) {
        if (channel.filter(ChatChannel::ringsMentions).isEmpty()) {
            return Set.of();
        }
        return Set.copyOf(mentionRepository.mentionedUserIds(message.getId()));
    }

    private boolean isViewing(final UUID recipientId, final UUID channelId) {
        try {
            return presencePort.isViewing(recipientId, channelId);
        } catch (RuntimeException ex) {
            LOGGER.debug("Presence unavailable for user {} in channel {}; treating as absent",
                    recipientId, channelId, ex);
            return false;
        }
    }

    private void enqueue(final ChatMessage message,
                         final String status,
                         final UUID recipientId,
                         final ChannelType channelType,
                         final UUID courseId,
                         final UUID organizationId) {
        final ChatMessageEventPayload payload = new ChatMessageEventPayload(
                message.getId(),
                message.getChannelId(),
                message.getAuthorId(),
                recipientId,
                message.getCreatedAt(),
                status,
                EVENT_TYPE,
                channelType == null ? null : channelType.name(),
                message.getAuthorType() == AuthorType.AGENT ? agentDisplayName : null,
                courseId
        );
        final EventEnvelope<ChatMessageEventPayload> envelope =
                EventEnvelope.create(EVENT_TYPE, PRODUCER, organizationId, payload);
        outboxWriter.enqueue(envelope.eventId(), EVENT_TYPE, AGGREGATE_TYPE, message.getChannelId(), envelope);
        metrics.recordPublished(channelType);
    }

    /**
     * Publishes a moderation block outbox event.
     *
     * @param message persisted blocked message.
     */
    public void publishBlocked(final ChatMessage message) {
        Objects.requireNonNull(message, "message must not be null");
        final Optional<ChatChannel> channel = channelRepository.findById(message.getChannelId());
        final UUID courseId = channel.map(ChatChannel::getCourseId).orElse(null);
        final UUID organizationId = channel.map(ChatChannel::getOrganizationId).orElse(null);

        final com.utn.socialnotifications.chat.dto.ChatMessageBlockedEventPayload payload =
                new com.utn.socialnotifications.chat.dto.ChatMessageBlockedEventPayload(
                        message.getId(),
                        message.getAuthorId(),
                        message.getChannelId(),
                        courseId
                );
        final String eventType = "CHAT_MESSAGE_BLOCKED";
        final EventEnvelope<com.utn.socialnotifications.chat.dto.ChatMessageBlockedEventPayload> envelope =
                EventEnvelope.create(eventType, PRODUCER, organizationId, payload);
        outboxWriter.enqueue(envelope.eventId(), eventType, AGGREGATE_TYPE, message.getChannelId(), envelope);
    }
}
