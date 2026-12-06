package ar.edu.utn.frc.tup.p4.support;

import ar.edu.utn.frc.tup.p4.entities.ProcessedEventEntity;
import ar.edu.utn.frc.tup.p4.repositories.ProcessedEventRepository;

import java.util.List;
import java.util.UUID;

/**
 * Looks up and cleans {@code processed_events} rows by {@code eventId} alone, whatever the organization
 * and consumer of the row: the table is keyed by {@code (organization_id, consumer, event_id)}, and the
 * integration tests only care that an event was, or was not, recorded.
 */
public final class TestProcessedEvents {

    private TestProcessedEvents() {
    }

    /**
     * Tells whether any row records the event.
     *
     * @param repository the dedupe table
     * @param eventId the event identifier
     * @return {@code true} when a row exists for any organization or consumer
     */
    public static boolean contains(ProcessedEventRepository repository, UUID eventId) {
        return !rowsOf(repository, eventId).isEmpty();
    }

    /**
     * Deletes every row that records the event.
     *
     * @param repository the dedupe table
     * @param eventId the event identifier
     */
    public static void delete(ProcessedEventRepository repository, UUID eventId) {
        repository.deleteAll(rowsOf(repository, eventId));
    }

    private static List<ProcessedEventEntity> rowsOf(ProcessedEventRepository repository, UUID eventId) {
        return repository.findAll().stream().filter(row -> eventId.equals(row.getEventId())).toList();
    }
}
