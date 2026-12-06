package ar.edu.utn.frc.tup.p4.events.kafka;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

/** Immutable platform-event envelope retained until Kafka acknowledges it. */
@Entity
@Table(name = "platform_event_outbox")
@SuppressWarnings("PMD.CommentSize")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class PlatformEventOutboxEntity {

    /** Database column width matching the persisted aggregate type enum names. */
    private static final int AGGREGATE_TYPE_COLUMN_LENGTH = 16;

    /** Monotonic delivery order, including repeated events of one aggregate. */
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Business aggregate id used as the Kafka key (attempt or challenge). */
    @Column(name = "message_key", nullable = false)
    private String messageKey;

    /** Local aggregate kind used to validate organization ownership before dispatch. */
    @Enumerated(EnumType.STRING)
    @Column(name = "aggregate_type", nullable = false, length = AGGREGATE_TYPE_COLUMN_LENGTH)
    private PlatformEventAggregateType aggregateType;

    /** Owning organization; null only for global catalogue events; local metadata excluded from the Kafka envelope. */
    @Column(name = "organization_id")
    private UUID organizationId;

    /** Destination captured with the event. */
    @Column(nullable = false)
    private String topic;

    /** Serialized envelope, including its stable event id and timestamp. */
    @JdbcTypeCode(SqlTypes.LONGVARCHAR)
    @Column(name = "event_body", nullable = false)
    private String eventBody;

    /** Creation time for operational diagnosis. */
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    /** Kafka acknowledgement time; null while delivery is pending. */
    @Column(name = "published_at")
    private Instant publishedAt;

    /** Failed delivery attempts so far; it never stops the retries, it only lengthens the wait. */
    @Column(nullable = false)
    private int attempts;

    /** Earliest time of the next attempt; null while the row has not failed. */
    @Column(name = "next_attempt_at")
    private Instant nextAttemptAt;
}
