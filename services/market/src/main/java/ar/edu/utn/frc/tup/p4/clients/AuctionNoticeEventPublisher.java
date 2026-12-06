package ar.edu.utn.frc.tup.p4.clients;

import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;

import java.util.UUID;

/**
 * Outbound port publishing auction notices to the platform event bus
 * (US-8395 / Task-11471), the auction counterpart of
 * {@link GoalEventPublisher}.
 */
public interface AuctionNoticeEventPublisher {

    /**
     * Publishes the given envelope to the given topic inside the caller's
     * active transaction.
     *
     * @param topic      destination topic name
     * @param organizationId organization of the auction the notice is about
     * @param noticeId   identifier of the notice row, the outbox aggregate id
     * @param messageKey Kafka message key of the event (course id)
     * @param envelope   the fully built event envelope to publish
     */
    void publish(String topic, UUID organizationId, Long noticeId, String messageKey, EventEnvelope<?> envelope);
}
