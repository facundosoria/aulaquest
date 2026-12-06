package ar.edu.utn.frc.tup.p4.shared.persistence.repository;

import ar.edu.utn.frc.tup.p4.shared.persistence.entity.OutboxEventEntity;

/** Idempotent storage of the single active closure event of an attempt. */
public interface ClosureOutboxInserts {

    /**
     * Inserts a closure unless the attempt already has an active one.
     *
     * @param event serialized closure row
     * @return one for an insert, zero for an existing active closure
     */
    int insertClosureIfAbsent(OutboxEventEntity event);
}
