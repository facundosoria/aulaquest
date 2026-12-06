package com.utn.socialnotifications.chat.websocket;

import com.utn.socialnotifications.chat.live.ChatDelivery;
import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import com.utn.socialnotifications.chat.service.UnreadWindowService;
import java.security.Principal;
import java.util.UUID;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessagingException;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.stereotype.Component;

/**
 * Lets a client subscribe to a channel's broadcast only while it belongs to that channel.
 *
 * <p>Authenticating the upgrade is not enough: once connected, a client picks its own destinations,
 * so {@code /topic/channels/{channelId}} would otherwise let anybody read any conversation by
 * guessing an id. The membership is checked here, on the SUBSCRIBE frame, against the same active
 * membership every repository query joins on.</p>
 *
 * <p>Everything else is refused, not ignored. The simple broker matches a wildcard subscription such as
 * {@code /topic/**} or {@code /topic/*}{@code /<channelId>} against the destination of every message, so a
 * guard that only looked at destinations starting with {@code /topic/channels/} would let a client that is
 * in no channel read all of them. Only a channel topic, after the membership check, and the user queues
 * exactly as written are allowed. Spring resolves a user queue against the session's own principal, so a
 * client cannot name somebody else's queue.</p>
 *
 * <p>An authorised subscription is also where a reconnecting client is caught up: this is the one
 * place that already knows the frame is a SUBSCRIBE, which channel it names, and that the person is
 * allowed to read it.</p>
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public final class ChannelSubscriptionInterceptor implements ChannelInterceptor {

    /** Destination prefix of a channel broadcast, from section 6 of the canon. */
    public static final String CHANNEL_TOPIC_PREFIX = "/topic/channels/";

    /** Prefix Spring resolves against the session's own principal. */
    private static final String USER_PREFIX = "/user";

    /** The one private queue a client may subscribe to, exactly as written, never a pattern. */
    public static final String PRIVATE_QUEUE_DESTINATION = USER_PREFIX + ChatDelivery.PRIVATE_QUEUE;

    /** Notice that a channel became read-only. A literal, never a pattern. */
    public static final String STATUS_QUEUE_DESTINATION = USER_PREFIX + ChatDelivery.STATUS_QUEUE;

    /** Answer of a refused send. A literal, never a pattern. */
    public static final String ERROR_QUEUE_DESTINATION = USER_PREFIX + StompSendExceptionHandler.ERROR_QUEUE;

    /** JSON problem of a refused send. A literal, never a pattern. */
    public static final String PROBLEM_QUEUE_DESTINATION = USER_PREFIX + StompSendExceptionHandler.PROBLEM_QUEUE;

    /** Feedback of a send the server refused, such as a blocked message. A literal, never a pattern. */
    public static final String CHAT_FEEDBACK_QUEUE_DESTINATION =
            USER_PREFIX + StompSendExceptionHandler.CHAT_FEEDBACK_QUEUE;

    /** Activity of the channels of the caller, for the global connection. A literal, never a pattern. */
    public static final String ACTIVITY_QUEUE_DESTINATION = USER_PREFIX + ChatDelivery.ACTIVITY_QUEUE;

    /**
     * Bell events of NotificationWebSocketPublisher. A literal, never a pattern. Spelled out here so
     * the chat package does not depend on the notifications package.
     */
    public static final String NOTIFICATIONS_QUEUE_DESTINATION = USER_PREFIX + "/queue/notifications";

    /** Active memberships. */
    private final ChatChannelMemberRepository memberRepository;

    /** Catch-up of a session that was disconnected. */
    private final ChatMissedMessageReplay replay;

    /** Pending unread windows. */
    private final UnreadWindowService window_service;

    /**
     * Creates the interceptor.
     *
     * @param members active membership repository.
     * @param missedMessages catch-up of a reconnecting session.
     * @param unread_windows pending unread windows.
     */
    public ChannelSubscriptionInterceptor(final ChatChannelMemberRepository members,
                                          final ChatMissedMessageReplay missedMessages,
                                          final UnreadWindowService unread_windows) {
        this.memberRepository = members;
        this.replay = missedMessages;
        this.window_service = unread_windows;
    }

    @Override
    public Message<?> preSend(final Message<?> message, final MessageChannel channel) {
        final StompHeaderAccessor accessor = StompHeaderAccessor.wrap(message);
        if (!StompCommand.SUBSCRIBE.equals(accessor.getCommand())) {
            return message;
        }
        final String destination = accessor.getDestination();
        if (PRIVATE_QUEUE_DESTINATION.equals(destination)
                || STATUS_QUEUE_DESTINATION.equals(destination)
                || ERROR_QUEUE_DESTINATION.equals(destination)
                || PROBLEM_QUEUE_DESTINATION.equals(destination)
                || CHAT_FEEDBACK_QUEUE_DESTINATION.equals(destination)
                || ACTIVITY_QUEUE_DESTINATION.equals(destination)
                || NOTIFICATIONS_QUEUE_DESTINATION.equals(destination)) {
            return message;
        }
        if (destination == null || !destination.startsWith(CHANNEL_TOPIC_PREFIX)) {
            throw new MessagingException(message, "403 " + destination);
        }
        final String topicPath = destination.substring(CHANNEL_TOPIC_PREFIX.length());
        final boolean eventsTopic = topicPath.endsWith(ChatDelivery.EVENTS_SUFFIX);
        final String channelPart = eventsTopic
                ? topicPath.substring(0, topicPath.length() - ChatDelivery.EVENTS_SUFFIX.length())
                : topicPath;
        final UUID channelId = uuidOrNull(channelPart);
        final UUID userId = userId(accessor.getUser());
        if (channelId == null || userId == null
                || !memberRepository.existsByChannelIdAndUserIdAndLeftAtIsNull(channelId, userId)) {
            throw new MessagingException(message, "403 " + destination);
        }
        if (!eventsTopic) {
            window_service.cancel(userId, channelId);
            replay.replay(channelId, userId, accessor.getSessionId(),
                    accessor.getFirstNativeHeader(ChatMissedMessageReplay.LAST_ACK_HEADER));
        }
        return message;
    }

    /**
     * Reads the user id out of the session's principal.
     *
     * @param user principal bound at the handshake, null on a session that never authenticated.
     * @return the user id, or null when there is none to read.
     */
    private UUID userId(final Principal user) {
        return user == null ? null : uuidOrNull(user.getName());
    }

    /**
     * Parses an identifier without throwing on a client-supplied value.
     *
     * @param value raw value.
     * @return the identifier, or null when the value is not one.
     */
    private UUID uuidOrNull(final String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }
}
