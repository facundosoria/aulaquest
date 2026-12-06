package com.utn.socialnotifications.chat.live;

import com.utn.socialnotifications.chat.websocket.GatewayHandshakeInterceptor;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.WebSocketMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.WebSocketHandlerDecorator;

/**
 * Renews presence from a STOMP heartbeat.
 *
 * <p>A heartbeat is a newline on the socket. It never becomes a
 * STOMP frame, so the inbound interceptor does not see it. Without
 * this, someone who stays in the room and does not type drops out
 * of presence when the window ends.</p>
 */
@SuppressWarnings("PMD.CommentSize")
public final class ChatPresenceHeartbeatDecorator extends WebSocketHandlerDecorator {

    /** Presence layer. */
    private final ChatPresence presence;

    /** Global presence. A raw heartbeat is all an idle session sends. */
    private final ChatUserPresence userPresence;

    /**
     * Creates the decorator.
     *
     * @param delegate next handler.
     * @param chatPresence per-channel presence.
     * @param chatUserPresence global presence of the person.
     */
    public ChatPresenceHeartbeatDecorator(final WebSocketHandler delegate,
                                          final ChatPresence chatPresence,
                                          final ChatUserPresence chatUserPresence) {
        super(delegate);
        this.presence = chatPresence;
        this.userPresence = chatUserPresence;
    }

    @Override
    public void handleMessage(final WebSocketSession session, final WebSocketMessage<?> message) throws Exception {
        if (isHeartbeat(message)) {
            renew(session);
        }
        super.handleMessage(session, message);
    }

    /**
     * A STOMP heartbeat is an empty frame or a lone newline.
     *
     * @param message socket message.
     * @return true when the message is a heartbeat.
     */
    static boolean isHeartbeat(final WebSocketMessage<?> message) {
        if (message.getPayloadLength() == 0) {
            return true;
        }
        if (!(message instanceof TextMessage text)) {
            return false;
        }
        final String payload = text.getPayload();
        return "\n".equals(payload) || "\r\n".equals(payload);
    }

    private void renew(final WebSocketSession session) {
        final Object rawUser = session.getAttributes().get(GatewayHandshakeInterceptor.USER_ID_ATTRIBUTE);
        final UUID userId = rawUser instanceof String name ? uuidOrNull(name) : null;
        if (userId == null) {
            return;
        }
        // Before the rooms: a session with no subscription still has the application open.
        userPresence.markOnline(userId);
        for (final UUID channelId : channelsOf(session)) {
            presence.markPresent(channelId, userId, session.getId());
        }
    }

    @SuppressWarnings("unchecked")
    private static Set<UUID> channelsOf(final WebSocketSession session) {
        final Object held = session.getAttributes().get(ChatPresenceInterceptor.CHANNELS_ATTRIBUTE);
        if (!(held instanceof Set<?> channels)) {
            return Set.of();
        }
        synchronized (channels) {
            return new LinkedHashSet<>((Set<UUID>) channels);
        }
    }

    private static UUID uuidOrNull(final String value) {
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }
}
