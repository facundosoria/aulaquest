package com.utn.socialnotifications.notifications.stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.notifications.websocket.NotificationWebSocketPublisher;
import com.utn.socialnotifications.support.Organizations;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.core.StringRedisTemplate;

class RedisNotificationFanoutTest {

    private StringRedisTemplate redisTemplate;
    private ObjectMapper objectMapper;
    private NotificationStreamRegistry streamRegistry;
    private NotificationWebSocketPublisher webSocketPublisher;
    private RedisNotificationFanout fanout;

    @BeforeEach
    void set_up() {
        redisTemplate = mock(StringRedisTemplate.class);
        objectMapper = new ObjectMapper().findAndRegisterModules();
        streamRegistry = mock(NotificationStreamRegistry.class);
        webSocketPublisher = mock(NotificationWebSocketPublisher.class);
        fanout = new RedisNotificationFanout(redisTemplate, objectMapper, streamRegistry, webSocketPublisher,
                "notifications-test");
    }

    @Test
    void publish_sends_json_envelope_to_redis() throws Exception {
        UUID userId = UUID.randomUUID();
        NotificationStreamEvent event = event(3);

        fanout.publish(Organizations.ORG_A, userId, event);

        ArgumentCaptor<String> payload = ArgumentCaptor.forClass(String.class);
        verify(redisTemplate).convertAndSend(eq(RedisNotificationFanout.TOPIC), payload.capture());
        RedisNotificationEnvelope envelope = objectMapper.readValue(payload.getValue(), RedisNotificationEnvelope.class);
        assertEquals(userId, envelope.userId());
        assertEquals(event.type(), envelope.event().type());
        assertEquals(3L, envelope.event().unreadCount());
    }

    @Test
    void publish_failure_is_fail_open() {
        when(redisTemplate.convertAndSend(anyString(), anyString()))
                .thenThrow(new RedisConnectionFailureException("down"));

        fanout.publish(Organizations.ORG_A, UUID.randomUUID(), event(1));

        verify(redisTemplate).convertAndSend(eq(RedisNotificationFanout.TOPIC), anyString());
    }

    @Test
    void message_from_other_node_is_replayed_locally() throws Exception {
        UUID userId = UUID.randomUUID();
        NotificationStreamEvent event = event(5);
        String json = objectMapper.writeValueAsString(new RedisNotificationEnvelope("other-node", Organizations.ORG_A, userId, event));

        fanout.onMessage(message(json), null);

        verify(streamRegistry).sendEvent(Organizations.ORG_A, userId, event);
        verify(webSocketPublisher).send(userId, event);
    }

    @Test
    void message_without_organization_is_dropped() throws Exception {
        UUID userId = UUID.randomUUID();
        String json = objectMapper.writeValueAsString(new RedisNotificationEnvelope("other-node", null, userId, event(5)));

        fanout.onMessage(message(json), null);

        verify(streamRegistry, never()).sendEvent(org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
        verify(webSocketPublisher, never()).send(org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any());
    }

    @Test
    void invalid_message_is_ignored() {
        fanout.onMessage(message("not-json"), null);

        verify(streamRegistry, never()).sendEvent(org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
        verify(webSocketPublisher, never()).send(org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any());
    }

    private static NotificationStreamEvent event(final long unreadCount) {
        return new NotificationStreamEvent(NotificationStreamEventType.NOTIFICATION_RECEIVED,
                Instant.parse("2026-10-01T10:00:00Z"), unreadCount, null);
    }

    private static Message message(final String body) {
        Message message = mock(Message.class);
        when(message.getBody()).thenReturn(body.getBytes(StandardCharsets.UTF_8));
        return message;
    }
}
