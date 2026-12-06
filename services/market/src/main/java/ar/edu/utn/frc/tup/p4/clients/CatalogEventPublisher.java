package ar.edu.utn.frc.tup.p4.clients;

import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import java.util.UUID;

/**
 * Outbound port publishing catalog offer events to the platform event bus
 * (US-1052 T02). Plain interface with no Spring annotations, following the
 * same {@code clients/} convention as {@link OrderEventPublisher}.
 *
 * <p>The caller passes the routing explicitly, so the event payload stays a
 * plain data record and the choice of message key stays with the caller.</p>
 */
public interface CatalogEventPublisher {

    /**
     * Publishes the given envelope to the given topic.
     *
     * @param topic destination topic name
     * @param organizationId organization of the offer, stored in the outbox row
     * @param offerId internal identifier of the offer the event is about
     * @param messageKey Kafka message key of the event
     * @param envelope the fully built event envelope to publish
     */
    void publish(String topic, UUID organizationId, Long offerId, String messageKey, EventEnvelope<?> envelope);
}
