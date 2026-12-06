package com.utn.socialnotifications.notifications.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Entity representing an outbox event for transactional message relay.
 */
@Entity
@Table(name = "outbox_event")
@SuppressWarnings("PMD.CommentSize")
public class OutboxEvent {

    /** Maximum length for event and aggregate type columns. */
    private static final int TYPE_LENGTH = 120;

    /** Maximum length for status column. */
    private static final int STATUS_LENGTH = 20;

    /** Maximum length for the Kafka message key. */
    private static final int MESSAGE_KEY_LENGTH = 255;

    /** Maximum length for the stored failure reason. */
    private static final int ERROR_LENGTH = 500;

    /** Primary key identifier of the outbox record. */
    @Id
    @Column(name = "outbox_id", nullable = false, updatable = false)
    private UUID outboxId;

    /** Source event identifier for consumer idempotency. */
    @Column(name = "event_id", nullable = false, updatable = false)
    private UUID eventId;

    /** Domain event type. */
    @Column(name = "event_type", nullable = false, updatable = false, length = TYPE_LENGTH)
    private String eventType;

    /** Aggregate type representing the affected business entity. */
    @Column(name = "aggregate_type", nullable = false, updatable = false, length = TYPE_LENGTH)
    private String aggregateType;

    /** Identifier of the affected business aggregate. */
    @Column(name = "aggregate_id", nullable = false, updatable = false)
    private UUID aggregateId;

    /** Destination topic name in the message broker. */
    @Column(name = "destination_topic", nullable = false, updatable = false, length = TYPE_LENGTH)
    private String destinationTopic;

    /** Kafka record key. Null means the relay uses the aggregate id. */
    @Column(name = "message_key", length = MESSAGE_KEY_LENGTH)
    private String messageKey;

    /** Serialized JSON payload of the event envelope. */
    @Column(name = "payload", nullable = false, updatable = false, columnDefinition = "TEXT")
    private String payload;

    /** Current publication status. */
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = STATUS_LENGTH)
    private OutboxStatus status;

    /** Number of publication attempts. */
    @Column(name = "attempts", nullable = false)
    private int attempts;

    /** Why the last publication attempt failed; null while no attempt failed. */
    @Column(name = "last_error", length = ERROR_LENGTH)
    private String lastError;

    /** Instant from which the relay may try this row again; a lease while a replica owns it. */
    @Column(name = "next_attempt_at", nullable = false)
    private Instant nextAttemptAt;

    /** Timestamp when the outbox record was created. */
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /** Timestamp when the event was confirmed published by the broker. */
    @Column(name = "published_at")
    private Instant publishedAt;

    /**
     * Default constructor required by JPA.
     */
    protected OutboxEvent() {
        // Required by JPA.
    }

    /**
     * Creates a new pending outbox event.
     *
     * @param eventIdValue domain event UUID.
     * @param eventTypeValue domain event type.
     * @param aggregateTypeValue aggregate type.
     * @param aggregateIdValue aggregate UUID.
     * @param targetTopic Kafka destination topic.
     * @param jsonPayload serialized JSON envelope.
     * @param creationTimestamp creation timestamp.
     */
    public OutboxEvent(final UUID eventIdValue,
                       final String eventTypeValue,
                       final String aggregateTypeValue,
                       final UUID aggregateIdValue,
                       final String targetTopic,
                       final String jsonPayload,
                       final Instant creationTimestamp) {
        this.outboxId = UUID.randomUUID();
        this.eventId = Objects.requireNonNull(eventIdValue, "eventId must not be null");
        this.eventType = Objects.requireNonNull(eventTypeValue, "eventType must not be null");
        this.aggregateType = Objects.requireNonNull(aggregateTypeValue, "aggregateType must not be null");
        this.aggregateId = Objects.requireNonNull(aggregateIdValue, "aggregateId must not be null");
        this.destinationTopic = Objects.requireNonNull(targetTopic, "targetTopic must not be null");
        this.payload = Objects.requireNonNull(jsonPayload, "payload must not be null");
        this.status = OutboxStatus.PENDING;
        this.attempts = 0;
        this.createdAt = Objects.requireNonNull(creationTimestamp, "createdAt must not be null");
        this.nextAttemptAt = creationTimestamp;
    }

    /**
     * Keeps the row away from other replicas until the given instant.
     *
     * @param leasedUntil instant from which the row is due again.
     */
    public final void renewLease(final Instant leasedUntil) {
        this.nextAttemptAt = Objects.requireNonNull(leasedUntil, "leasedUntil must not be null");
    }

    /**
     * Records one failed publication attempt.
     *
     * @param error why it failed.
     * @param retryAt instant of the next attempt.
     * @param exhausted whether the row gives up instead of waiting for another attempt.
     */
    public final void recordFailure(final String error, final Instant retryAt, final boolean exhausted) {
        this.attempts++;
        this.lastError = truncate(error);
        if (exhausted) {
            this.status = OutboxStatus.FAILED;
            return;
        }
        this.nextAttemptAt = Objects.requireNonNull(retryAt, "retryAt must not be null");
    }

    private static String truncate(final String value) {
        if (value == null || value.isBlank()) {
            return "Unknown publish failure";
        }
        return value.length() <= ERROR_LENGTH ? value : value.substring(0, ERROR_LENGTH);
    }

    /**
     * Increments the retry attempts count.
     */
    public final void incrementAttempts() {
        this.attempts++;
    }

    /**
     * Marks the outbox event as published.
     *
     * @param publishedTimestamp timestamp of successful publication.
     */
    public final void markPublished(final Instant publishedTimestamp) {
        this.status = OutboxStatus.PUBLISHED;
        this.publishedAt = publishedTimestamp;
    }

    /**
     * Marks the outbox event as permanently failed.
     */
    public final void markFailed() {
        this.status = OutboxStatus.FAILED;
    }

    /**
     * Gets outbox record identifier.
     *
     * @return outbox UUID.
     */
    public UUID getOutboxId() {
        return outboxId;
    }

    /**
     * Gets domain event identifier.
     *
     * @return event UUID.
     */
    public UUID getEventId() {
        return eventId;
    }

    /**
     * Gets event type.
     *
     * @return event type string.
     */
    public String getEventType() {
        return eventType;
    }

    /**
     * Gets aggregate type.
     *
     * @return aggregate type string.
     */
    public String getAggregateType() {
        return aggregateType;
    }

    /**
     * Gets aggregate identifier.
     *
     * @return aggregate UUID.
     */
    public UUID getAggregateId() {
        return aggregateId;
    }

    /**
     * Gets destination topic.
     *
     * @return destination topic name.
     */
    public String getDestinationTopic() {
        return destinationTopic;
    }

    /**
     * Sets the Kafka record key used by the relay.
     *
     * @param key message key, or null to fall back to the aggregate id.
     */
    public void assignMessageKey(final String key) {
        this.messageKey = key;
    }

    /**
     * Gets the Kafka record key.
     *
     * @return message key, or null when the relay should use the aggregate id.
     */
    public String getMessageKey() {
        return messageKey;
    }

    /**
     * Gets JSON payload.
     *
     * @return payload string.
     */
    public String getPayload() {
        return payload;
    }

    /**
     * Gets current publication status.
     *
     * @return outbox status enum.
     */
    public OutboxStatus getStatus() {
        return status;
    }

    /**
     * Gets number of publication attempts.
     *
     * @return attempts count.
     */
    public int getAttempts() {
        return attempts;
    }

    /**
     * Gets the instant from which the row may be tried again.
     *
     * @return next attempt instant.
     */
    public Instant getNextAttemptAt() {
        return nextAttemptAt;
    }

    /**
     * Gets why the last attempt failed.
     *
     * @return failure reason, or null when no attempt failed.
     */
    public String getLastError() {
        return lastError;
    }

    /**
     * Gets creation timestamp.
     *
     * @return created instant.
     */
    public Instant getCreatedAt() {
        return createdAt;
    }

    /**
     * Gets publication timestamp.
     *
     * @return published instant or null.
     */
    public Instant getPublishedAt() {
        return publishedAt;
    }

    @Override
    public final boolean equals(final Object other) {
        if (this == other) {
            return true;
        }
        if (other == null || getClass() != other.getClass()) {
            return false;
        }
        final OutboxEvent that = (OutboxEvent) other;
        return Objects.equals(outboxId, that.outboxId);
    }

    @Override
    public final int hashCode() {
        return Objects.hashCode(outboxId);
    }

    @Override
    public final String toString() {
        return "OutboxEvent{outboxId=" + outboxId
                + ", eventId=" + eventId
                + ", eventType='" + eventType + '\''
                + ", aggregateId=" + aggregateId
                + ", status=" + status
                + ", attempts=" + attempts + '}';
    }
}
