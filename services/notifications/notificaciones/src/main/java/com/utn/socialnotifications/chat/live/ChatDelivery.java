package com.utn.socialnotifications.chat.live;

import com.utn.socialnotifications.chat.block.ChatUserBlockRepository;
import com.utn.socialnotifications.chat.model.ChatChannelMember;
import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.SimpMessageType;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * The one place that pushes a message into the broker of this replica, and the one that counts what
 * reached a client and what did not.
 *
 * <p>Live delivery and the catch-up of a reconnection both end here, which is what keeps the two
 * from disagreeing about the destination, about swallowing a failed push, or about what gets
 * counted.</p>
 *
 * <p>A push fails when the session on the other end is already gone, or when it stopped reading and
 * hit the buffer limit of the transport. Neither is worth an exception on the path that produced the
 * message: the message is in the database and the client will ask for it again when it reconnects.
 * It is worth a number, which is what {@code chat.delivery.failed} is for.</p>
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public final class ChatDelivery {

    /** Destination prefix of a channel broadcast, from section 6 of the canon. */
    public static final String TOPIC_PREFIX = "/topic/channels/";

    /** Suffix of the topic that carries non-message channel events (pins, polls, receipts, typing). */
    public static final String EVENTS_SUFFIX = "/events";

    /** Private queue of the canon. */
    public static final String PRIVATE_QUEUE = "/queue/messages";

    /** Private queue that carries a channel closing. */
    public static final String STATUS_QUEUE = "/queue/channel-status";

    /** Private queue that tells a person something happened in one of their channels. */
    public static final String ACTIVITY_QUEUE = "/queue/chat-activity";

    /** Private queue where the author reads the feedback of their sends and of the course agent. */
    public static final String FEEDBACK_QUEUE = "/queue/chat-feedback";

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(ChatDelivery.class);

    /** Broker of this replica. */
    private final SimpMessagingTemplate messagingTemplate;

    /** Active memberships, to know who an activity concerns. */
    private final ChatChannelMemberRepository memberRepository;

    /** Peer blocks; null when not available (HU-13 decision A). */
    private final ChatUserBlockRepository blockRepository;

    /** Pushes that reached the broker. */
    private final Counter sent;

    /** Pushes that did not, which is a session that is gone or not reading. */
    private final Counter failed;

    /**
     * Creates the delivery.
     *
     * @param messaging broker of this replica, taken lazily: this is used from inside the
     *                  configuration of the broker that creates it.
     * @param meters metric registry.
     * @param members active memberships.
     * @param blocks peer block table; null when not available.
     */
    @Autowired
    public ChatDelivery(@Lazy final SimpMessagingTemplate messaging, final MeterRegistry meters,
                        final ChatChannelMemberRepository members,
                        @Autowired(required = false) final ChatUserBlockRepository blocks) {
        this.messagingTemplate = messaging;
        this.memberRepository = members;
        this.blockRepository = blocks;
        this.sent = meters.counter("chat.delivery.sent");
        this.failed = meters.counter("chat.delivery.failed");
    }

    /**
     * Pushes a message to everybody of this replica subscribed to the channel.
     *
     * @param channelId channel the message belongs to.
     * @param message what the client receives.
     */
    public void broadcast(final UUID channelId, final ChatLiveMessage message) {
        push(TOPIC_PREFIX + channelId, () -> messagingTemplate.convertAndSend(TOPIC_PREFIX + channelId, message));
    }

    /**
     * Broadcasts a non-message event to everybody subscribed to the channel's event topic.
     *
     * @param channelId channel the event belongs to.
     * @param event event payload.
     */
    public void broadcastChannelEvent(final UUID channelId, final Object event) {
        final String destination = TOPIC_PREFIX + channelId + EVENTS_SUFFIX;
        push(destination, () -> messagingTemplate.convertAndSend(destination, event));
    }

    /**
     * Broadcasts a non-message event only after the current transaction commits, so a subscriber that
     * reloads the channel never sees an event for data that is not visible yet. Outside a transaction it
     * broadcasts immediately.
     *
     * @param channelId channel the event belongs to.
     * @param event event payload.
     */
    public void broadcastChannelEventAfterCommit(final UUID channelId, final Object event) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            broadcastChannelEvent(channelId, event);
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                broadcastChannelEvent(channelId, event);
            }
        });
    }

    /**
     * Broadcasts a moderation event to everybody of this replica subscribed to the channel.
     *
     * @param channelId channel the message belongs to.
     * @param event moderation event payload.
     */
    public void broadcastModerated(final UUID channelId, final ChatMessageModeratedEvent event) {
        push(TOPIC_PREFIX + channelId, () -> messagingTemplate.convertAndSend(TOPIC_PREFIX + channelId, event));
    }

    /**
     * Tells one user that a channel stopped accepting messages.
     *
     * @param userId user to notify.
     * @param notice what closed.
     */
    public void notifyChannelStatus(final UUID userId, final ChannelAccessNotice notice) {
        push(STATUS_QUEUE, () -> messagingTemplate.convertAndSendToUser(userId.toString(), STATUS_QUEUE, notice));
    }

    /**
     * Tells one user that a message entered one of their channels. The user may have no session on this
     * replica, in which case the broker drops it, and that is fine: another replica holds their session.
     *
     * @param userId user to notify.
     * @param event what happened.
     */
    public void notifyActivity(final UUID userId, final ChatActivityEvent event) {
        push(ACTIVITY_QUEUE, () -> messagingTemplate.convertAndSendToUser(userId.toString(), ACTIVITY_QUEUE, event));
    }

    /**
     * Tells the author how their course-agent mention is going.
     *
     * @param userId author.
     * @param feedback pending, timeout or unavailable payload.
     */
    public void notifyAgentFeedback(final UUID userId, final AgentFeedback feedback) {
        push(FEEDBACK_QUEUE, () -> messagingTemplate.convertAndSendToUser(userId.toString(), FEEDBACK_QUEUE, feedback));
    }

    /**
     * Tells every member of a channel but the author that a message entered it. A member list that cannot
     * be read is counted and swallowed: the message is stored and the client asks for its counters again.
     *
     * @param channelId channel the message belongs to.
     * @param messageId message identifier.
     * @param authorId author, who needs no announcement of their own message.
     * @param createdAt when the message was stored.
     */
    public void announceActivity(final UUID channelId, final UUID messageId, final UUID authorId,
                                 final Instant createdAt) {
        final ChatActivityEvent event = new ChatActivityEvent(channelId, messageId, authorId, createdAt);
        final List<ChatChannelMember> recipients;
        try {
            recipients = memberRepository.findByChannelIdAndLeftAtIsNull(channelId);
        } catch (RuntimeException ex) {
            failed.increment();
            LOGGER.warn("Could not list the members of {} to announce activity", channelId, ex);
            return;
        }
        for (ChatChannelMember member : recipients) {
            if (!authorId.equals(member.getUserId()) && !blockedBetween(authorId, member.getUserId())) {
                notifyActivity(member.getUserId(), event);
            }
        }
    }

    /**
     * Pushes a message to one session and no other, which is what a catch-up needs: the other
     * sessions of the same person missed nothing.
     *
     * @param sessionId session to deliver to.
     * @param message what the client receives.
     */
    public void sendToSession(final String sessionId, final ChatLiveMessage message) {
        final SimpMessageHeaderAccessor accessor = SimpMessageHeaderAccessor.create(SimpMessageType.MESSAGE);
        accessor.setSessionId(sessionId);
        accessor.setLeaveMutable(true);
        push(PRIVATE_QUEUE, () -> messagingTemplate.convertAndSendToUser(sessionId, PRIVATE_QUEUE, message,
                accessor.getMessageHeaders()));
    }

    private boolean blockedBetween(final UUID a, final UUID b) {
        if (blockRepository == null) {
            return false;
        }
        return blockRepository.existsByBlockerIdAndBlockedIdAndActiveTrue(a, b)
                || blockRepository.existsByBlockerIdAndBlockedIdAndActiveTrue(b, a);
    }

    /**
     * Runs one push, counting how it went.
     *
     * @param destination where it was going, for the log.
     * @param delivery the push itself.
     */
    private void push(final String destination, final Runnable delivery) {
        try {
            delivery.run();
            sent.increment();
        } catch (RuntimeException ex) {
            failed.increment();
            LOGGER.warn("Could not deliver to {}; the message is stored and will be asked for again", destination, ex);
        }
    }
}
