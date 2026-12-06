package ar.edu.utn.frc.tup.p4.clients;

import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.dtos.events.SagaRouting;
import java.util.UUID;

/**
 * Outbound port publishing domain events to the platform event bus
 * (US-138 T05, CD3). Plain interface with no Spring annotations (HD1),
 * following the same {@code clients/} convention as
 * {@link BankHoldClient}: no
 * {@code events/}/{@code ports/} package exists in this layered project.
 * T07 will add a real Kafka+outbox implementation without changing any
 * caller of this interface (D1).
 */
public interface OrderEventPublisher {

    /**
     * Publishes the given envelope to the given topic, for the order named by
     * its {@code OrderScopedPayload}.
     *
     * @param topic destination topic name
     * @param organizationId organization of the order, stored in the outbox row
     * @param envelope the fully built event envelope to publish
     */
    void publishForOrder(String topic, UUID organizationId, EventEnvelope<?> envelope);

    /**
     * Publishes the given envelope with its own routing, for an event that
     * belongs to no order, such as a goal contributor's item (US-9474 T03).
     *
     * @param topic destination topic name
     * @param routing aggregate and message key of the event
     * @param envelope the fully built event envelope to publish
     */
    void publish(String topic, SagaRouting routing, EventEnvelope<?> envelope);
}
