package com.utn.socialnotifications.chat.live;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.SimpMessageType;
import org.springframework.messaging.support.MessageBuilder;

class SessionDeliveryDeduplicatorTest {

    private StringRedisTemplate redis;

    @SuppressWarnings("unchecked")
    private final ValueOperations<String, String> values = mock(ValueOperations.class);

    private SimpleMeterRegistry meters;

    private SessionDeliveryDeduplicator deduplicator;

    @BeforeEach
    void setUp() {
        redis = mock(StringRedisTemplate.class);
        when(redis.opsForValue()).thenReturn(values);
        meters = new SimpleMeterRegistry();
        deduplicator = new SessionDeliveryDeduplicator(redis, meters, new ChatRedisGuard(meters));
    }

    @Test
    void theSameMessageReachesASessionOnlyOnce() {
        when(values.setIfAbsent(anyString(), eq("1"), eq(Duration.ofSeconds(60)))).thenReturn(true, false);
        Message<ChatLiveMessage> frame = frame();
        MessageChannel channel = mock(MessageChannel.class);

        assertSame(frame, deduplicator.preSend(frame, channel));
        assertNull(deduplicator.preSend(frame, channel));
        assertEquals(1.0, meters.get("chat.delivery.dedup.dropped").counter().count());
    }

    private static Message<ChatLiveMessage> frame() {
        SimpMessageHeaderAccessor accessor = SimpMessageHeaderAccessor.create(SimpMessageType.MESSAGE);
        accessor.setSessionId("session-1");
        accessor.setLeaveMutable(true);
        ChatLiveMessage live = new ChatLiveMessage(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                "hi", Instant.parse("2026-04-01T12:00:00Z"));
        return MessageBuilder.createMessage(live, accessor.getMessageHeaders());
    }
}
