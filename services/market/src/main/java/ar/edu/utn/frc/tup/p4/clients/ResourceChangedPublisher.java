package ar.edu.utn.frc.tup.p4.clients;

import ar.edu.utn.frc.tup.p4.dtos.events.ResourceChangedPayloadDto;

import java.util.Optional;
import java.util.UUID;

/**
 * Outbound port of the {@code RESOURCE_CHANGED} signal (tpi-market#445):
 * one outbox row on {@code market.events}, keyed by course id, written in
 * the caller's transaction after the change, so a rollback sends nothing.
 */
public interface ResourceChangedPublisher {

    /**
     * Signals a change, at most once per organization and payload in the
     * current physical transaction.
     *
     * @param organizationId organization of the changed entity
     * @param courseId course cohort id, the message key
     * @param aggregateId id of the entity that triggered the change
     * @param payload resource, scope and audience
     * @return id of the row written, or empty when this transaction already
     *     signalled the same payload
     * @throws IllegalStateException when no transaction is active
     */
    Optional<UUID> publish(UUID organizationId, String courseId, Long aggregateId,
                           ResourceChangedPayloadDto payload);
}
