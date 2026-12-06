package ar.edu.utn.frc.tup.p4.reporting.entities;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * Unit tests for the lifecycle timestamp of {@link ProcessedEvent}.
 */
@Tag("unit")
@DisplayName("Unit tests for ProcessedEvent")
class ProcessedEventTest {

    @Test
    @DisplayName("stampProcessedAt: an event without an instant receives the current UTC instant")
    void stampProcessedAt_noInstant_stampsUtcNow() {
        // GIVEN
        ProcessedEvent event = new ProcessedEvent();
        event.setConsumer("challenges-results-consumer");
        event.setEventId("evt-1");

        // WHEN
        event.stampProcessedAt();

        // THEN
        assertNotNull(event.getProcessedAt());
        assertEquals(ZoneOffset.UTC, event.getProcessedAt().getOffset());
    }

    @Test
    @DisplayName("stampProcessedAt: an existing instant is preserved")
    void stampProcessedAt_existingInstant_isKept() {
        // GIVEN
        OffsetDateTime stamped = OffsetDateTime.of(2026, 10, 1, 12, 0, 0, 0, ZoneOffset.UTC);
        ProcessedEvent event = new ProcessedEvent();
        event.setProcessedAt(stamped);

        // WHEN
        event.stampProcessedAt();

        // THEN
        assertEquals(stamped, event.getProcessedAt());
    }

    @Test
    @DisplayName("stampProcessedAt: an instant with a non-UTC offset is preserved as-is")
    void stampProcessedAt_nonUtcOffset_isKeptUnchanged() {
        // GIVEN
        OffsetDateTime stamped = OffsetDateTime.of(2026, 10, 1, 12, 0, 0, 0, ZoneOffset.ofHours(2));
        ProcessedEvent event = new ProcessedEvent();
        event.setProcessedAt(stamped);

        // WHEN
        event.stampProcessedAt();

        // THEN
        assertSame(stamped, event.getProcessedAt());
        assertEquals(ZoneOffset.ofHours(2), event.getProcessedAt().getOffset());
    }
}
