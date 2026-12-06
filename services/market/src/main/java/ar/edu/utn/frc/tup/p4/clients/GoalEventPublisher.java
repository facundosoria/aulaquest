package ar.edu.utn.frc.tup.p4.clients;

import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import java.util.UUID;

/**
 * Outbound port publishing collective goal events to the platform event bus
 * (US-9479 T02 / Task-9560).
 */
public interface GoalEventPublisher {

    /**
     * Publishes the given envelope to the given topic.
     *
     * @param topic destination topic name
     * @param organizationId organization of the goal, stored in the outbox row
     * @param goalId internal identifier of the collective goal
     * @param messageKey Kafka message key of the event (course id)
     * @param envelope the fully built event envelope to publish
     */
    void publish(String topic, UUID organizationId, Long goalId, String messageKey, EventEnvelope<?> envelope);
}
