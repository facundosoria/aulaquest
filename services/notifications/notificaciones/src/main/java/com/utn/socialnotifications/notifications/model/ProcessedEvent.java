package com.utn.socialnotifications.notifications.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * Processed bus event used for consumer idempotency.
 */
@Entity
@Table(name = "processed_events")
public class ProcessedEvent {

    /** Consumer group maximum length. */
    private static final int CONSUMER_GROUP_LENGTH = 120;

    /** Event identifier. */
    @Id
    @Column(name = "event_id", nullable = false, updatable = false)
    private UUID eventId;

    /** Processing timestamp. */
    @Column(name = "processed_at", nullable = false)
    private Instant processedAt;

    /** Consumer group that processed the event. */
    @Column(name = "consumer_group", nullable = false, length = CONSUMER_GROUP_LENGTH)
    private String consumerGroup;

    /**
     * Required by JPA.
     */
    protected ProcessedEvent() {
        // Required by JPA.
    }

    /**
     * Creates a processed event row.
     *
     * @param processedEventId event identifier.
     * @param processedTimestamp processing timestamp.
     * @param groupId consumer group.
     */
    public ProcessedEvent(final UUID processedEventId, final Instant processedTimestamp, final String groupId) {
        this.eventId = processedEventId;
        this.processedAt = processedTimestamp;
        this.consumerGroup = groupId;
    }

    /**
     * Gets event identifier.
     *
     * @return event identifier.
     */
    public UUID getEventId() {
        return eventId;
    }

    /**
     * Gets processing timestamp.
     *
     * @return processing timestamp.
     */
    public Instant getProcessedAt() {
        return processedAt;
    }

    /**
     * Gets consumer group.
     *
     * @return consumer group.
     */
    public String getConsumerGroup() {
        return consumerGroup;
    }
}
