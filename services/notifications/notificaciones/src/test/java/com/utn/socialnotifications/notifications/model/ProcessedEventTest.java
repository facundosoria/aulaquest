package com.utn.socialnotifications.notifications.model;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ProcessedEventTest {

    @Test
    void exposesConstructorValues() {
        UUID eventId = UUID.randomUUID();
        Instant processedAt = Instant.now();
        ProcessedEvent processedEvent = new ProcessedEvent(eventId, processedAt, "social-notifications-group");

        assertEquals(eventId, processedEvent.getEventId());
        assertEquals(processedAt, processedEvent.getProcessedAt());
        assertEquals("social-notifications-group", processedEvent.getConsumerGroup());
    }
}