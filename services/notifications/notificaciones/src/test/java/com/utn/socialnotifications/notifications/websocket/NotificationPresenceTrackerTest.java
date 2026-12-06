package com.utn.socialnotifications.notifications.websocket;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.security.Principal;
import java.time.Duration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.messaging.Message;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.messaging.SessionConnectEvent;
import org.springframework.web.socket.messaging.SessionDisconnectEvent;

class NotificationPresenceTrackerTest {

    private StringRedisTemplate redisTemplate;

    @SuppressWarnings("unchecked")
    private final ValueOperations<String, String> values = mock(ValueOperations.class);

    private NotificationPresenceTracker tracker;

    @BeforeEach
    void set_up() {
        redisTemplate = mock(StringRedisTemplate.class);
        when(redisTemplate.opsForValue()).thenReturn(values);
        tracker = new NotificationPresenceTracker(redisTemplate, 30);
    }

    @Test
    void connect_and_disconnect_update_presence_key() {
        Principal user = () -> "user-1";

        tracker.onConnected(connectEvent(user, "session-1"));
        tracker.onDisconnected(new SessionDisconnectEvent(this, connectMessage(user, "session-1"), "session-1",
                CloseStatus.NORMAL, user));

        verify(values).set("notifications:presence:user-1:session-1", "1", Duration.ofSeconds(30));
        verify(redisTemplate).delete("notifications:presence:user-1:session-1");
    }

    @Test
    void missing_user_or_redis_failure_is_ignored() {
        when(redisTemplate.opsForValue()).thenThrow(new RedisConnectionFailureException("down"));
        when(redisTemplate.delete("notifications:presence:user-1:session-4"))
                .thenThrow(new RedisConnectionFailureException("down"));

        tracker.onConnected(connectEvent(() -> "user-1", "session-1"));
        tracker.onConnected(connectEvent(null, "session-2"));
        tracker.onDisconnected(new SessionDisconnectEvent(this, connectMessage(null, "session-3"), "session-3",
                CloseStatus.NORMAL, null));
        tracker.onDisconnected(new SessionDisconnectEvent(this, connectMessage(() -> "user-1", "session-4"),
                "session-4", CloseStatus.NORMAL, () -> "user-1"));

        verify(redisTemplate).opsForValue();
        verify(redisTemplate).delete(eq("notifications:presence:user-1:session-4"));
    }

    private SessionConnectEvent connectEvent(final Principal user, final String sessionId) {
        return new SessionConnectEvent(this, connectMessage(user, sessionId));
    }

    private Message<byte[]> connectMessage(final Principal user, final String sessionId) {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.CONNECT);
        accessor.setUser(user);
        accessor.setSessionId(sessionId);
        return MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
    }
}
