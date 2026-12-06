package ar.edu.utn.frc.tup.p4.entities;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * Unit test for {@link ProcessedEventEntity} (US-138 T07, saga-messaging
 * spec: "Idempotent consumption by eventId"). Plain construction test, no
 * persistence context.
 */
class ProcessedEventEntityTest {

    private static final UUID EVENT_ID = UUID.randomUUID();
    private static final String EVENT_TYPE = "HOLD_CREATED";

    @Test
    @DisplayName("builder: carries eventId, eventType and processedAt")
    void builder_shouldCarryDocumentedFields() {
        Instant processedAt = Instant.now();

        ProcessedEventEntity entity = ProcessedEventEntity.builder()
                .eventId(EVENT_ID)
                .eventType(EVENT_TYPE)
                .processedAt(processedAt)
                .build();

        assertNotNull(entity);
        assertEquals(EVENT_ID, entity.getEventId());
        assertEquals(EVENT_TYPE, entity.getEventType());
        assertEquals(processedAt, entity.getProcessedAt());
    }
}
