package com.utn.socialnotifications.notifications.externalgroup;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import com.utn.socialnotifications.chat.dto.ExternalGroupBroadcastRequested;
import com.utn.socialnotifications.notifications.model.OutboxEvent;
import com.utn.socialnotifications.notifications.repository.OutboxEventRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class ExternalGroupBroadcastOutboxTest {

    private static final Instant NOW = Instant.parse("2026-10-06T12:00:00Z");

    @Test
    void aBroadcastIsStoredForTheRelay() {
        OutboxEventRepository outbox = mock(OutboxEventRepository.class);
        ExternalGroupBroadcastOutbox recorder = new ExternalGroupBroadcastOutbox(
                outbox, Clock.fixed(NOW, ZoneOffset.UTC), "chat.events");
        UUID eventId = UUID.fromString("33333333-3333-3333-3333-333333333333");
        UUID courseId = UUID.fromString("11111111-1111-1111-1111-111111111111");

        recorder.record(new ExternalGroupBroadcastRequested(eventId, courseId, "{\"ok\":true}"));

        ArgumentCaptor<OutboxEvent> saved = ArgumentCaptor.forClass(OutboxEvent.class);
        verify(outbox).save(saved.capture());
        assertEquals(eventId, saved.getValue().getEventId());
        assertEquals(ExternalGroupBroadcastListener.EVENT_TYPE, saved.getValue().getEventType());
        assertEquals(ExternalGroupBroadcastOutbox.AGGREGATE_TYPE, saved.getValue().getAggregateType());
        assertEquals(courseId, saved.getValue().getAggregateId());
        assertEquals("chat.events", saved.getValue().getDestinationTopic());
        assertEquals(courseId.toString(), saved.getValue().getMessageKey());
        assertEquals("{\"ok\":true}", saved.getValue().getPayload());
        assertEquals(NOW, saved.getValue().getCreatedAt());
    }
}
