package ar.edu.utn.frc.tup.p4.reporting.services;

import java.util.UUID;

/** Idempotency registry for reporting ingestion consumers. */
@SuppressWarnings("PMD.CommentSize")
public interface ProcessedEventRegistry {

    /**
     * Checks whether an event is new and records it when accepted.
     * @param organizationId organization identifier
     * @param eventId the unique event identifier
     * @param eventType eventType carried by the envelope
     * @param sourceTopic Kafka topic the event was read from
     * @param consumer logical name of the consumer accepting the event
     * @return true to process the event, false if it is a duplicate
     */
    boolean shouldProcess(UUID organizationId, String eventId, String eventType, String sourceTopic, String consumer);

    /**
     * Registers an event that belongs to the platform, not to an organization. Only the parameter
     * catalogue declarations are platform events; any other event type is rejected.
     *
     * @param eventId event identifier
     * @param eventType event type
     * @param sourceTopic source topic
     * @param consumer logical consumer
     * @return true when this is the first accepted event
     */
    boolean shouldProcessPlatformEvent(String eventId, String eventType, String sourceTopic, String consumer);

    /**
     * Read-only duplicate probe without inserting a marker.
     *
     * @param organizationId organization identifier
     * @param eventId unique event identifier
     * @param consumer logical consumer name
     * @return true when already recorded for this organization and consumer
     */
    default boolean isProcessed(UUID organizationId, String eventId, String consumer) {
        return false;
    }
}
