package com.utn.socialnotifications.chat.moderation.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Objects;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * JPA Entity representing a transactional outbox event for content moderation.
 */
@Entity
@Table(name = "chat_moderation_outbox")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ModerationOutboxEvent {

    /**
     * Maximum length for the stored failure reason.
     */
    private static final int ERROR_LENGTH = 500;

    /**
     * Unique identifier for the outbox event.
     */
    @Id
    @Column(name = "event_id", updatable = false, nullable = false)
    private UUID eventId;

    /**
     * Type of the aggregate root (e.g. ChatMessage).
     */
    @Column(name = "aggregate_type", nullable = false)
    private String aggregateType;

    /**
     * ID of the aggregate root.
     */
    @Column(name = "aggregate_id", nullable = false)
    private String aggregateId;

    /**
     * Specific type of the event (e.g. MODERATION_REQUESTED).
     */
    @Column(name = "event_type", nullable = false)
    private String eventType;

    /**
     * JSON payload containing event data.
     */
    @Column(name = "payload", nullable = false, columnDefinition = "TEXT")
    private String payload;

    /**
     * Processing status of the outbox event.
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private OutboxStatus status;

    /**
     * Retry count for failed publish attempts.
     */
    @Column(name = "retry_count", nullable = false)
    private int retryCount;

    /**
     * Creation timestamp in UTC.
     */
    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    /**
     * Timestamp when the event was successfully processed.
     */
    @Column(name = "processed_at")
    private OffsetDateTime processedAt;

    /**
     * Next time this row may be retried or leased.
     */
    @Column(name = "next_attempt_at", nullable = false)
    private Instant nextAttemptAt;

    /**
     * Last publish error message.
     */
    @Column(name = "last_error", length = ERROR_LENGTH)
    private String lastError;

    /**
     * Lifecycle callback executed before entity persistence.
     */
    @PrePersist
    protected final void onCreate() {
        if (eventId == null) {
            eventId = UUID.randomUUID();
        }
        if (status == null) {
            status = OutboxStatus.PENDING;
        }
        if (createdAt == null) {
            createdAt = OffsetDateTime.now();
        }
        if (nextAttemptAt == null) {
            nextAttemptAt = createdAt != null ? createdAt.toInstant() : Instant.now();
        }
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
     * Marks this row as successfully processed and sent to Kafka.
     *
     * @param now processing timestamp.
     */
    public void markProcessed(final OffsetDateTime now) {
        this.status = OutboxStatus.PROCESSED;
        this.processedAt = Objects.requireNonNull(now, "now must not be null");
    }

    /**
     * Records one failed send attempt.
     *
     * @param error failure message.
     * @param retryAt next retry timestamp.
     * @param exhausted whether this was the last attempt.
     */
    public void recordFailure(final String error, final Instant retryAt, final boolean exhausted) {
        this.retryCount++;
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
}
