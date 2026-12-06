package ar.edu.utn.frc.tup.p4.administration.services;

/**
 * Publishes the pending Transactional Outbox rows to Kafka.
 */
public interface OutboxPublisherService {

    /**
     * Publishes the pending batch and marks the acknowledged rows.
     */
    void publishPendingMessages();
}
