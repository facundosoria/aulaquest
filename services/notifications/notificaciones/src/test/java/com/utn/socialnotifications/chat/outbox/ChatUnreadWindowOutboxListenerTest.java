package com.utn.socialnotifications.chat.outbox;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.utn.socialnotifications.chat.conversation.RoomKind;
import com.utn.socialnotifications.chat.metrics.ChatNotificationMetrics;
import com.utn.socialnotifications.chat.service.ChatUnreadWindowExpired;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder;

class ChatUnreadWindowOutboxListenerTest {

    @Test
    void enqueuesUnreadWindowEnvelopeWithoutEventVersion() throws Exception {
        ChatOutboxWriter writer = mock(ChatOutboxWriter.class);
        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        ChatUnreadWindowOutboxListener listener = new ChatUnreadWindowOutboxListener(
                writer, new ChatNotificationMetrics(meterRegistry));
        UUID recipientId = UUID.randomUUID();
        UUID channelId = UUID.randomUUID();
        UUID senderId = UUID.randomUUID();
        Instant startedAt = Instant.parse("2026-10-03T13:55:00Z");

        listener.onWindowExpired(new ChatUnreadWindowExpired(
                recipientId, channelId, RoomKind.GROUP, senderId, 3, startedAt));

        ArgumentCaptor<Object> envelope = ArgumentCaptor.forClass(Object.class);
        verify(writer).enqueue(any(UUID.class), eq(ChatUnreadWindowOutboxListener.EVENT_TYPE),
                eq("chat_unread_window"), eq(recipientId), envelope.capture());

        JsonNode json = mapper().readTree(mapper().writeValueAsString(envelope.getValue()));
        assertEquals(ChatUnreadWindowOutboxListener.EVENT_TYPE, json.get("event_type").asText());
        assertFalse(json.has("event_version"));
        assertTrue(json.hasNonNull("event_id"));
        assertTrue(json.hasNonNull("timestamp"));
        assertEquals("tema-11-chat", json.get("producer").asText());
        assertEquals(recipientId.toString(), json.get("payload").get("recipient_id").asText());
        assertEquals(channelId.toString(), json.get("payload").get("channel_id").asText());
        assertEquals("GROUP", json.get("payload").get("channel_type").asText());
        assertEquals(senderId.toString(), json.get("payload").get("sender_id").asText());
        assertEquals(3, json.get("payload").get("unread_count").asInt());
        assertEquals(startedAt.toString(), json.get("payload").get("window_started_at").asText());
        assertEquals(1.0D, meterRegistry.get(ChatNotificationMetrics.EVENTS_PUBLISHED)
                .tag(ChatNotificationMetrics.TAG_CHANNEL_TYPE, "course_group")
                .counter().count());
    }

    private static ObjectMapper mapper() {
        return Jackson2ObjectMapperBuilder.json()
                .propertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE)
                .featuresToDisable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
                .build();
    }
}
