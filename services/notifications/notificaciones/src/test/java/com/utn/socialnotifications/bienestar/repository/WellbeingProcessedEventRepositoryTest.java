package com.utn.socialnotifications.bienestar.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.utn.socialnotifications.bienestar.model.WellbeingProcessedEvent;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@Transactional
class WellbeingProcessedEventRepositoryTest {

    private static final Instant NOW = Instant.parse("2026-10-19T10:00:00Z");

    private final WellbeingProcessedEventRepository repository;

    @Autowired
    WellbeingProcessedEventRepositoryTest(final WellbeingProcessedEventRepository processedEvents) {
        this.repository = processedEvents;
    }

    @Test
    void storesAndFindsProcessedEvents() {
        UUID eventId = UUID.randomUUID();

        repository.saveAndFlush(new WellbeingProcessedEvent(eventId, NOW));

        assertTrue(repository.existsById(eventId));
        assertEquals(NOW, repository.findById(eventId).orElseThrow().getProcessedAt());
    }

    @Test
    void purgesOnlyTheRowsOlderThanTheCutoff() {
        UUID oldEvent = UUID.randomUUID();
        UUID freshEvent = UUID.randomUUID();
        repository.saveAllAndFlush(java.util.List.of(
                new WellbeingProcessedEvent(oldEvent, NOW.minusSeconds(86_400)),
                new WellbeingProcessedEvent(freshEvent, NOW)));

        long deleted = repository.deleteByProcessedAtBefore(NOW.minusSeconds(3_600));

        assertEquals(1, deleted);
        assertTrue(repository.existsById(freshEvent));
        assertFalse(repository.existsById(oldEvent));
    }
}
