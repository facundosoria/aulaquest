package ar.edu.utn.frc.tup.p4.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

/** Durable Kafka record awaiting relay. */
@Entity
@Table(name = "integration_outbox_event")
@Getter
@Setter
@NoArgsConstructor
public class IntegrationOutboxEvent {

    /** Maximum length of a Kafka topic name stored by this service. */
    private static final int TOPIC_MAX_LENGTH = 255;

    /** Maximum length of a Kafka message key stored by this service. */
    private static final int MESSAGE_KEY_MAX_LENGTH = 512;

    /** Database identifier, distinct from the event's contract identifier. */
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    /** Event identifier preserved in the Kafka envelope and headers. */
    @Column(name = "event_id", nullable = false, unique = true)
    private UUID eventId;

    /** Kafka topic to which the relay sends the record. */
    @Column(nullable = false, length = TOPIC_MAX_LENGTH)
    private String topic;

    /** Kafka partitioning key of the record. */
    @Column(name = "message_key", nullable = false, length = MESSAGE_KEY_MAX_LENGTH)
    private String messageKey;

    /** Serialized JSON envelope; it is deliberately never re-serialized by the relay. */
    @Column(nullable = false, columnDefinition = "TEXT")
    private String payload;

    /** JSON map of Kafka header name to Base64 bytes. */
    @Column(name = "headers_json", nullable = false, columnDefinition = "TEXT")
    private String headersJson;

    /** Time when the originating transaction enqueued the record. */
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    /** Earliest time at which the relay may attempt this record. */
    @Column(name = "available_at", nullable = false)
    private Instant availableAt;

    /** Time at which Kafka acknowledged the record. */
    @Column(name = "published_at")
    private Instant publishedAt;

    /** Number of failed relay attempts. */
    @Column(nullable = false)
    private int attempts;

    /** Expiration time of the current relay lease. */
    @Column(name = "locked_until")
    private Instant lockedUntil;

    /** Token identifying the relay instance that holds the lease. */
    @Column(name = "lock_token")
    private UUID lockToken;
}
