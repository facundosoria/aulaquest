package ar.edu.utn.frc.tup.p4.administration.services;

import ar.edu.utn.frc.tup.p4.administration.entities.GlobalParameter;

import java.util.UUID;

/**
 * Records, inside the transaction that changes a global parameter, the event that
 * announces the change to the other services (Transactional Outbox, US-01 T4).
 * The row is later forwarded to Kafka by the outbox publisher.
 */
public interface ParameterChangeRecorder {

    /**
     * Writes the configuration-changed event of a parameter into the outbox.
     * It must be called within the transaction that persisted the change, so that
     * the change and its event are saved together or not at all.
     *
     * @param savedParameter parameter persisted with its new value and version
     * @param previousValue value before the change, or null if there was none
     */
    void record(GlobalParameter savedParameter, Object previousValue);

    /**
     * Writes an organization-owned parameter change with tenant routing metadata.
     *
     * @param savedParameter parameter persisted with its new value and version
     * @param previousValue value before the change, or null if there was none
     * @param organizationId owning organization
     */
    default void record(GlobalParameter savedParameter, Object previousValue, UUID organizationId) {
        record(savedParameter, previousValue);
    }
}
