package ar.edu.utn.frc.tup.p4.administration.services;

import ar.edu.utn.frc.tup.p4.administration.dtos.audit.AdministrativeAuditEventDto;

import java.util.UUID;

/**
 * Publishes administrative actions to the identity.audit.events stream through the
 * transactional outbox (S2 2.3). Meant for the ADMIN facades over T07 (S4-S6).
 */
public interface AdministrativeAuditPublisher {

    /**
     * Appends the event inside the caller's read-write transaction.
     *
     * @param event action, target, targetKey, actorId and actorRole required
     */
    void publish(AdministrativeAuditEventDto event);

    /**
     * Publishes an audit event associated with an organization.
     *
     * @param event administrative action to publish
     * @param organizationId organization associated with the action
     */
    default void publish(AdministrativeAuditEventDto event, UUID organizationId) {
        publish(event);
    }
}
