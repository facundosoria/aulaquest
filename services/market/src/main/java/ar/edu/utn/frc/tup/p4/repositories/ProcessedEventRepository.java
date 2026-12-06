package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.ProcessedEventEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

/**
 * Repository interface for the idempotent-consumption dedupe table
 * (US-138 T07, saga-messaging spec: "Idempotent consumption by eventId"),
 * keyed by {@code (organization_id, consumer, event_id)}.
 * {@code existsById} (inherited from {@link JpaRepository}) with a
 * {@link ProcessedEventEntity.Key} is the dedupe check used by
 * {@code ProcessedEventService} (KD7).
 */
@Repository
public interface ProcessedEventRepository extends JpaRepository<ProcessedEventEntity, ProcessedEventEntity.Key> {
}
