package com.utn.socialnotifications.notifications.websocket;

import java.security.Principal;
import java.time.Duration;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.event.EventListener;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.messaging.SessionConnectEvent;
import org.springframework.web.socket.messaging.SessionDisconnectEvent;

/**
 * Tracks active WebSocket sessions in Redis for concurrent sessions and presence.
 */
@Component
public final class NotificationPresenceTracker {

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(NotificationPresenceTracker.class);

    /** Redis key prefix. */
    private static final String PREFIX = "notifications:presence:";

    /** Redis template. */
    private final StringRedisTemplate redisTemplate;

    /** Presence TTL. */
    private final Duration ttl;

    /**
     * Creates the tracker.
     *
     * @param template Redis template.
     * @param ttlSeconds presence TTL seconds.
     */
    public NotificationPresenceTracker(final StringRedisTemplate template,
                                       @Value("${app.notifications.websocket.presence-ttl-seconds:120}")
                                       final long ttlSeconds) {
        this.redisTemplate = template;
        this.ttl = Duration.ofSeconds(ttlSeconds);
    }

    /**
     * Records a connected WebSocket session.
     *
     * @param event session connected event.
     */
    @EventListener
    public void onConnected(final SessionConnectEvent event) {
        final StompHeaderAccessor accessor = StompHeaderAccessor.wrap(event.getMessage());
        final Principal user = accessor.getUser();
        final String sessionId = accessor.getSessionId();
        if (user == null || sessionId == null) {
            return;
        }
        try {
            redisTemplate.opsForValue().set(key(user.getName(), sessionId), "1", ttl);
        } catch (RuntimeException ex) {
            LOGGER.debug("Redis presence unavailable on websocket connect", ex);
        }
    }

    /**
     * Removes a disconnected WebSocket session.
     *
     * @param event session disconnect event.
     */
    @EventListener
    public void onDisconnected(final SessionDisconnectEvent event) {
        final Principal user = event.getUser();
        final String sessionId = event.getSessionId();
        if (user == null || sessionId == null) {
            return;
        }
        try {
            redisTemplate.delete(key(user.getName(), sessionId));
        } catch (RuntimeException ex) {
            LOGGER.debug("Redis presence unavailable on websocket disconnect", ex);
        }
    }

    private String key(final String userId, final String sessionId) {
        return PREFIX + Objects.requireNonNull(userId, "userId is required") + ":" + sessionId;
    }
}
