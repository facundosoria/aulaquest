package ar.edu.utn.frc.tup.p4.reporting.repositories;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.reporting.entities.ProcessedEvent;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.dao.DataIntegrityViolationException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Checks the two rules the deduplication table has to enforce (US-08 T1).
 */
@DataJpaTest
class ProcessedEventRepositoryTest {

    private static final String CONSUMER = "challenge-events";
    private static final String OTHER_CONSUMER = "course-events";
    private static final String EVENT_ID = "6a7f1c02-0f4a-4c2e-9a9d-1f0b2d3c4e5f";

    @Autowired
    private ProcessedEventRepository repository;

    private ProcessedEvent event(String consumer, String eventId, String aggregateKey, Integer version) {
        ProcessedEvent processedEvent = new ProcessedEvent();
        processedEvent.setOrganizationId(TestOrganizations.ORGANIZATION_ID);
        processedEvent.setConsumer(consumer);
        processedEvent.setEventId(eventId);
        processedEvent.setEventType("IntentoDesafioFinalizado");
        processedEvent.setSourceTopic("challenge.events");
        processedEvent.setAggregateKey(aggregateKey);
        processedEvent.setEventVersion(version);
        return processedEvent;
    }

    @Test
    @DisplayName("The same eventId cannot be inserted twice for the same consumer")
    void saveAndFlush_duplicateEventIdSameConsumer_throwsDataIntegrityViolationException() {
        repository.saveAndFlush(event(CONSUMER, EVENT_ID, "PAR-13", 1));

        assertThrows(DataIntegrityViolationException.class,
                () -> repository.saveAndFlush(event(CONSUMER, EVENT_ID, "PAR-13", 1)));
    }

    @Test
    @DisplayName("The same eventId is accepted for a different consumer")
    void saveAndFlush_sameEventIdDifferentConsumer_persistsSuccessfully() {
        repository.saveAndFlush(event(CONSUMER, EVENT_ID, "PAR-13", 1));
        repository.saveAndFlush(event(OTHER_CONSUMER, EVENT_ID, "PAR-13", 1));

        assertTrue(repository.existsByConsumerAndEventId(CONSUMER, EVENT_ID));
        assertTrue(repository.existsByConsumerAndEventId(OTHER_CONSUMER, EVENT_ID));
    }

    @Test
    @DisplayName("existsByConsumerAndEventId distinguishes an unseen event")
    void existsByConsumerAndEventId_unseenEvent_returnsFalse() {
        assertFalse(repository.existsByConsumerAndEventId(CONSUMER, EVENT_ID));
    }

    @Test
    @DisplayName("processed_at is automatically populated in UTC upon persisting")
    void saveAndFlush_validEvent_populatesProcessedAtInUtc() {
        ProcessedEvent saved = repository.saveAndFlush(event(CONSUMER, EVENT_ID, "PAR-13", 1));

        assertEquals(0, saved.getProcessedAt().getOffset().getTotalSeconds());
    }
}
