package com.utn.socialnotifications.chat.live;

import java.security.Principal;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.context.event.EventListener;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.messaging.SessionDisconnectEvent;

/**
 * Takes a person out of their channels when a WebSocket session ends.
 *
 * <p>Closing a tab or losing the network sends no UNSUBSCRIBE, so without this the person would stay
 * in every room the session had open until the presence window ends, and messages sent in the
 * meantime would be stored as already read with no notification. The channels of a session live in its
 * attributes, which are still on the disconnect event.</p>
 */
@Component
@SuppressWarnings({"PMD.CommentSize", "unchecked"})
public final class ChatPresenceDisconnectListener {

    /** Per-channel presence. */
    private final ChatPresence presence;

    /**
     * Creates the listener.
     *
     * @param chatPresence per-channel presence.
     */
    public ChatPresenceDisconnectListener(final ChatPresence chatPresence) {
        this.presence = chatPresence;
    }

    /**
     * Removes the session from every channel it was in.
     *
     * @param event the disconnect of a WebSocket session.
     */
    @EventListener
    public void onDisconnect(final SessionDisconnectEvent event) {
        final StompHeaderAccessor accessor = StompHeaderAccessor.wrap(event.getMessage());
        final Principal user = accessor.getUser() != null ? accessor.getUser() : event.getUser();
        final Map<String, Object> attributes = accessor.getSessionAttributes();
        final String sessionId = event.getSessionId();
        final UUID userId = user == null ? null : uuidOrNull(user.getName());
        if (attributes == null || userId == null || sessionId == null) {
            return;
        }
        for (final UUID channelId : snapshot(attributes)) {
            presence.markAbsent(channelId, userId, sessionId);
        }
    }

    /**
     * A copy of the channels of a session, so the Redis calls do not hold its lock.
     *
     * @param attributes session attributes.
     * @return the channels this session was in.
     */
    private Set<UUID> snapshot(final Map<String, Object> attributes) {
        final Object held = attributes.get(ChatPresenceInterceptor.CHANNELS_ATTRIBUTE);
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
