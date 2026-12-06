package com.utn.socialnotifications.chat.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** Durable chat event waiting for broker publication. */
@Entity
@Table(name = "chat_outbox_event")
@SuppressWarnings({"PMD.CommentSize", "checkstyle:DesignForExtension"})
public class ChatOutboxEvent {

    /** Maximum length for event, aggregate and topic columns. */
    private static final int TYPE_LENGTH = 120;

    /** Maximum length for status column. */
    private static final int STATUS_LENGTH = 20;

    /** Maximum length for recorded publish errors. */
    private static final int ERROR_LENGTH = 500;

    /** Primary key. */
    @Id
    @Column(name = "outbox_id", nullable = false, updatable = false)
    private UUID outboxId;

    /** Event id used by consumers for idempotency. */
    @Column(name = "event_id", nullable = false, updatable = false)
    private UUID eventId;

    /** Domain event type. */
    @Column(name = "event_type", nullable = false, updatable = false, length = TYPE_LENGTH)
    private String eventType;

    /** Aggregate category. */
    @Column(name = "aggregate_type", nullable = false, updatable = false, length = TYPE_LENGTH)
    private String aggregateType;

    /** Kafka record key source. */
    @Column(name = "aggregate_id", nullable = false, updatable = false)
    private UUID aggregateId;

    /** Broker topic. */
    @Column(name = "destination_topic", nullable = false, updatable = false, length = TYPE_LENGTH)
    private String destinationTopic;

    /** Serialized envelope. */
    @Column(name = "payload", nullable = false, updatable = false, columnDefinition = "TEXT")
    private String payload;

    /** Publication status. */
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = STATUS_LENGTH)
    private ChatOutboxStatus status;

    /** Publish attempts. */
    @Column(name = "attempts", nullable = false)
    private int attempts;

    /** Last publish error. */
    @Column(name = "last_error", length = ERROR_LENGTH)
    private String lastError;

    /** Next time this row may be retried. */
    @Column(name = "next_attempt_at")
    private Instant nextAttemptAt;

    /** Creation timestamp. */
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /** Successful publication timestamp. */
    @Column(name = "published_at")
    private Instant publishedAt;

    /** Default constructor required by JPA. */
    protected ChatOutboxEvent() {
        // Required by JPA.
    }

    /**
     * Creates a pending chat outbox row.
     *
     * @param eventIdValue event id.
     * @param eventTypeValue event type.
     * @param aggregateTypeValue aggregate type.
     * @param aggregateIdValue aggregate/key id.
     * @param topic destination topic.
     * @param jsonPayload serialized envelope.
     * @param now creation and first due time.
     */
    public ChatOutboxEvent(final UUID eventIdValue,
                           final String eventTypeValue,
                           final String aggregateTypeValue,
                           final UUID aggregateIdValue,
                           final String topic,
                           final String jsonPayload,
                           final Instant now) {
        this.outboxId = UUID.randomUUID();
        this.eventId = Objects.requireNonNull(eventIdValue, "eventId must not be null");
        this.eventType = Objects.requireNonNull(eventTypeValue, "eventType must not be null");
        this.aggregateType = Objects.requireNonNull(aggregateTypeValue, "aggregateType must not be null");
        this.aggregateId = Objects.requireNonNull(aggregateIdValue, "aggregateId must not be null");
        this.destinationTopic = Objects.requireNonNull(topic, "topic must not be null");
        this.payload = Objects.requireNonNull(jsonPayload, "payload must not be null");
        this.status = ChatOutboxStatus.PENDING;
        this.nextAttemptAt = Objects.requireNonNull(now, "now must not be null");
        this.createdAt = now;
    }

    /**
     * Marks this row as sent.
     *
     * @param now publication timestamp.
     */
    public void markPublished(final Instant now) {
        this.status = ChatOutboxStatus.PUBLISHED;
        this.publishedAt = Objects.requireNonNull(now, "now must not be null");
    }

    /**
     * Pushes the next attempt forward so other replicas skip this row until the lease expires.
     *
     * @param leasedUntil the instant the lease ends.
     */
    public void renewLease(final Instant leasedUntil) {
        this.nextAttemptAt = Objects.requireNonNull(leasedUntil, "leasedUntil must not be null");
    }

    /**
     * Records one failed send attempt.
     *
     * @param error failure message.
     * @param retryAt next retry timestamp.
     * @param exhausted whether this was the last attempt.
     */
    public void recordFailure(final String error, final Instant retryAt, final boolean exhausted) {
        this.attempts++;
        this.lastError = truncate(error);
        if (exhausted) {
            this.status = ChatOutboxStatus.FAILED;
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
     * Gets the event id.
     *
     * @return event id.
     */
    public UUID getEventId() {
        return eventId;
    }

    /**
     * Gets the event type.
     *
     * @return event type.
     */
    public String getEventType() {
        return eventType;
    }

    /**
     * Gets the aggregate id, used as Kafka key.
     *
     * @return aggregate id.
     */
    public UUID getAggregateId() {
        return aggregateId;
    }

    /**
     * Gets the destination topic.
     *
     * @return destination topic.
     */
    public String getDestinationTopic() {
        return destinationTopic;
    }

    /**
     * Gets the serialized payload.
     *
     * @return payload.
     */
    public String getPayload() {
        return payload;
    }

    /**
     * Gets the status.
     *
     * @return status.
     */
    public ChatOutboxStatus getStatus() {
        return status;
    }

    /**
     * Gets the number of attempts.
     *
     * @return attempts.
     */
    public int getAttempts() {
        return attempts;
    }

    /**
     * Gets the last error.
     *
     * @return last error.
     */
    public String getLastError() {
        return lastError;
    }

    /**
     * Gets the next attempt timestamp.
     *
     * @return next attempt timestamp.
     */
    public Instant getNextAttemptAt() {
        return nextAttemptAt;
    }

    /**
     * Gets the publication timestamp.
     *
     * @return publication timestamp.
     */
    public Instant getPublishedAt() {
        return publishedAt;
    }
}
