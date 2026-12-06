package ar.edu.utn.frc.tup.p4.administration.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Transactional Outbox row of the administration context.
 * The payload already holds the fully serialized event envelope.
 */
@Entity
@Table(name = "outbox_message", schema = "administration")
@Getter
@Setter
@NoArgsConstructor
public class OutboxMessage {

    /** Unique identifier of the outbox row. */
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    /** Aggregate type that produced the event. */
    @Column(name = "aggregate_type", nullable = false)
    private String aggregateType;

    /** Identifier of the aggregate that produced the event. */
    @Column(name = "aggregate_id", nullable = false)
    private String aggregateId;

    /** Parameter key, used as the Kafka Message Key. */
    @Column(name = "param_key", nullable = false)
    private String paramKey;

    /** Queryable copy of the eventType carried by the envelope. */
    @Column(name = "event_type", nullable = false)
    private String eventType;

    /** Full six-field envelope, already serialized as JSON. */
    @Column(name = "payload", nullable = false, columnDefinition = "TEXT")
    private String payload;

    /** Publication state of the row. */
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private OutboxStatus status;

    /** Instant when the business fact happened. */
    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    /** Instant when the broker acknowledged the event. */
    @Column(name = "published_at")
    private OffsetDateTime publishedAt;

    /** Number of publication attempts already performed (0 = not retried yet). */
    @Column(name = "retry_count", nullable = false)
    private Integer retryCount = 0;

    /** Instant after which the next attempt is allowed (null = ready now). */
    @Column(name = "next_attempt_at")
    private OffsetDateTime nextAttemptAt;

    /**
     * X-Request-Id of the originating HTTP request.
     * Null when the row is written outside a request.
     */
    @Column(name = "request_id", columnDefinition = "TEXT")
    private String requestId;

    /**
     * W3C traceparent of the originating HTTP request.
     * Null when the row is written outside a request.
     */
    @Column(name = "traceparent", columnDefinition = "TEXT")
    private String traceparent;

    /**
     * Destination topic of the event. Null means the default administration
     * topic configured for the publisher.
     */
    @Column(name = "topic")
    private String topic;

    /** Organization associated with the event, null for platform-wide events. */
    @Column(name = "organization_id")
    private UUID organizationId;
}
