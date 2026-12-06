package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.ProcessedEventEntity;

/**
 * HU66 CA3: la deduplicacion de los eventos consumidos del bus.
 *
 * <p>HU112: the key is {@code (organization_id, event_id)}.</p>
 */
public interface ProcessedEventRepository extends NoDeleteRepository<ProcessedEventEntity, ProcessedEventEntity.Key> {
}
