package com.utn.socialnotifications.chat.live;

import com.utn.socialnotifications.chat.websocket.ChannelSubscriptionInterceptor;
import java.security.Principal;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.stereotype.Component;

/**
 * Keeps the presence of a session alive out of the frames it already sends.
 *
 * <p>Subscribing to a channel is what puts somebody in the room, and unsubscribing takes them out; the
 * STOMP heartbeat of 25 s is what keeps them there. Nothing else is scheduled: when the frames stop, the
 * score goes stale and the person leaves the room on their own, which is CA3.</p>
 *
 * <p>The channels a session is in live in that session's own attributes, so they disappear with it
 * and there is no registry to clean up. This runs after the membership check, so a subscription that
 * was refused never reports anybody as present.</p>
 */
@Component
@SuppressWarnings({"PMD.CommentSize", "unchecked"})
public final class ChatPresenceInterceptor implements ChannelInterceptor {

    /** Session attribute holding the channels this session subscribed to. */
    static final String CHANNELS_ATTRIBUTE = "chatPresenceChannels";

    /** Session attribute holding the channel of each room subscription, to leave it on UNSUBSCRIBE. */
    static final String SUBSCRIPTIONS_ATTRIBUTE = "chatPresenceSubscriptions";

    /** Per-channel presence: who is in this room. */
    private final ChatPresence presence;

    /** Global presence: who has the application open, whatever room they are in. */
    private final ChatUserPresence userPresence;

    /**
     * Creates the interceptor.
     *
     * @param chatPresence per-channel presence.
     * @param chatUserPresence global presence of the person.
     */
    public ChatPresenceInterceptor(final ChatPresence chatPresence,
                                   final ChatUserPresence chatUserPresence) {
        this.presence = chatPresence;
        this.userPresence = chatUserPresence;
    }

    @Override
    public Message<?> preSend(final Message<?> message, final MessageChannel channel) {
        final StompHeaderAccessor accessor = StompHeaderAccessor.wrap(message);
        final Map<String, Object> attributes = accessor.getSessionAttributes();
        final Principal user = accessor.getUser();
        final UUID userId = user == null ? null : uuidOrNull(user.getName());
        final String sessionId = accessor.getSessionId();
        if (attributes == null || userId == null || sessionId == null) {
            return message;
        }
        // Being online does not depend on having a room open, so this comes before the rooms.
        userPresence.markOnline(userId);
        if (StompCommand.SUBSCRIBE.equals(accessor.getCommand())) {
            remember(attributes, accessor.getSubscriptionId(), accessor.getDestination());
        } else if (StompCommand.UNSUBSCRIBE.equals(accessor.getCommand())) {
            forget(attributes, accessor.getSubscriptionId(), userId, sessionId);
        }
        for (final UUID channelId : snapshot(attributes)) {
            presence.markPresent(channelId, userId, sessionId);
        }
        return message;
    }

    /**
     * Adds the channel of a subscription to the session, when the destination is one.
     *
     * @param attributes session attributes.
     * @param subscriptionId identifier the client gave the subscription.
     * @param destination destination of the SUBSCRIBE frame.
     */
    private void remember(final Map<String, Object> attributes, final String subscriptionId,
                          final String destination) {
        final String prefix = ChannelSubscriptionInterceptor.CHANNEL_TOPIC_PREFIX;
        if (destination == null || !destination.startsWith(prefix)) {
            return;
        }
        final UUID channelId = uuidOrNull(destination.substring(prefix.length()));
        if (channelId == null) {
            return;
        }
        final Set<UUID> channels = (Set<UUID>) attributes.computeIfAbsent(CHANNELS_ATTRIBUTE,
                key -> Collections.synchronizedSet(new LinkedHashSet<>()));
        channels.add(channelId);
        if (subscriptionId != null) {
            subscriptions(attributes).put(subscriptionId, channelId);
        }
    }

    /**
     * Takes the channel of a subscription out of the session when it was the last one to it, and the
     * person out of its room: closing a chat leaves it now, instead of the session renewing it for as long
     * as it stays connected.
     *
     * @param attributes session attributes.
     * @param subscriptionId identifier of the subscription closed.
     * @param userId person of the session.
     * @param sessionId identifier of the session.
     */
    private void forget(final Map<String, Object> attributes, final String subscriptionId, final UUID userId,
                        final String sessionId) {
        if (subscriptionId == null) {
            return;
        }
        final Map<String, UUID> subscriptions = subscriptions(attributes);
        final UUID channelId;
        synchronized (subscriptions) {
            channelId = subscriptions.remove(subscriptionId);
            if (channelId == null || subscriptions.containsValue(channelId)) {
                return;
            }
        }
        final Object held = attributes.get(CHANNELS_ATTRIBUTE);
        if (held instanceof Set<?> channels) {
            channels.remove(channelId);
        }
        presence.markAbsent(channelId, userId, sessionId);
    }

    /**
     * The channel of each room subscription of a session.
     *
     * @param attributes session attributes.
     * @return subscription identifier to channel, shared by the session.
     */
    private Map<String, UUID> subscriptions(final Map<String, Object> attributes) {
        return (Map<String, UUID>) attributes.computeIfAbsent(SUBSCRIPTIONS_ATTRIBUTE,
                key -> Collections.synchronizedMap(new HashMap<>()));
    }

    /**
     * A copy of the channels of a session, so the Redis calls do not hold its lock.
     *
     * @param attributes session attributes.
     * @return the channels this session is in.
     */
    private Set<UUID> snapshot(final Map<String, Object> attributes) {
        final Object held = attributes.get(CHANNELS_ATTRIBUTE);
        if (!(held instanceof Set<?> channels)) {
            return Set.of();
        }
        synchronized (channels) {
            return new LinkedHashSet<>((Set<UUID>) channels);
        }
    }

    /**
     * Parses an identifier without throwing on a value a client chose.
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
