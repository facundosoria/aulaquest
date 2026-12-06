package ar.edu.utn.frc.tup.p4.llm.outbox;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/**
 * Durable Kafka record. Its id and body remain unchanged across retries.
 */
@Entity
@Table(name = "llm_event_outbox")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class LlmOutboxEventEntity {

    /** UUID text length. */
    private static final int ID_LENGTH = 36;
    /** Event type maximum length. */
    private static final int EVENT_TYPE_LENGTH = 64;
    /** W3C traceparent fixed length. */
    private static final int TRACEPARENT_LENGTH = 55;
    /** Platform request id maximum length. */
    private static final int REQUEST_ID_LENGTH = 200;
    /** Outbox status maximum length. */
    private static final int STATUS_LENGTH = 16;
    /** Maximum persisted broker failure summary length. */
    private static final int ERROR_LENGTH = 1000;

    /** Stable event identifier and Kafka header value. */
    @Id
    @Column(name = "event_id", nullable = false, updatable = false)
    private UUID id;

    /** Attempt identifier and Kafka record key. */
    @Column(name = "aggregate_id", nullable = false, length = ID_LENGTH)
    private String aggregateId;

    /** Organization of the attempt captured when this immutable event was created. */
    @Column(name = "organization_id", nullable = false)
    private UUID organizationId;

    /** Canonical event type. */
    @Column(name = "event_type", nullable = false, length = EVENT_TYPE_LENGTH)
    private String eventType;

    /** Immutable serialized event envelope. */
    @JdbcTypeCode(SqlTypes.LONGVARCHAR)
    @Column(name = "event_body", nullable = false)
    private String eventBody;

    /** W3C trace context captured when the event was created. */
    @Column(nullable = false, length = TRACEPARENT_LENGTH)
    private String traceparent;

    /** Platform request correlation captured with the event. */
    @Column(name = "request_id", nullable = false, length = REQUEST_ID_LENGTH)
    private String requestId;

    /** Current delivery state. */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = STATUS_LENGTH)
    private LlmOutboxStatus status;

    /** Failed delivery count. */
    @Column(nullable = false)
    private int attempts;

    /** Event creation time. */
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    /** Broker acknowledgement time, if delivered. */
    @Column(name = "published_at")
    private Instant publishedAt;

    /** Earliest instant at which this row may be retried. */
    @Column(name = "next_attempt_at")
    private Instant nextAttemptAt;

    /** Last broker failure or retention decision for operational diagnosis. */
    @Column(name = "last_error", length = ERROR_LENGTH)
    private String lastError;

    /**
     * Defers an immutable request without consuming broker retries.
     * @param reason safe policy code
     * @param reviewAt next bounded eligibility review
     */
    public void retain(String reason, Instant reviewAt) {
        this.status = LlmOutboxStatus.HELD;
        this.lastError = reason;
        this.nextAttemptAt = reviewAt;
    }

    /** Returns a held event to delivery without resetting identity or retry count. */
    public void release() {
        this.status = LlmOutboxStatus.PENDING;
    }

    /** Marks a successful broker acknowledgement. */
    public void markPublished() {
        this.status = LlmOutboxStatus.PUBLISHED;
        this.publishedAt = Instant.now();
    }

    /**
     * Counts one failed delivery without changing the event id or body.
     * @param failedAt failure instant
     * @param retryDelay delay before another delivery is eligible
     * @param maxAttempts failed-attempt budget
     * @param failureSummary bounded diagnostic summary
     */
    public void markFailedAttempt(Instant failedAt, Duration retryDelay, int maxAttempts,
            String failureSummary) {
        this.attempts++;
        this.lastError = truncate(failureSummary);
        if (this.attempts >= maxAttempts) {
            this.status = LlmOutboxStatus.FAILED;
            return;
        }
        this.nextAttemptAt = failedAt.plus(retryDelay);
    }

    private String truncate(String value) {
        if (value == null || value.length() <= ERROR_LENGTH) {
            return value;
        }
        return value.substring(0, ERROR_LENGTH);
    }
}
