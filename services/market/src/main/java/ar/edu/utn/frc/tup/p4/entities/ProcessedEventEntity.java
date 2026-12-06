package ar.edu.utn.frc.tup.p4.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.io.Serializable;
import java.time.Instant;
import java.util.UUID;

/**
 * Idempotent-consumption record (US-138 T07, N2; saga-messaging spec:
 * "Idempotent consumption by eventId"), scoped per organization and consumer
 * (identity adoption, B3): the same {@code eventId} is processed once for each
 * {@code (organizationId, consumer)}. Written in the same transaction as the
 * state transition a consumed event/command answer caused: a duplicate hits
 * this table's primary key and the transaction rolls back (KD7).
 */
@Entity
@Table(name = "processed_events")
@IdClass(ProcessedEventEntity.Key.class)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ProcessedEventEntity {

    /**
     * Column length for the recorded event/command type.
     */
    public static final int EVENT_TYPE_LENGTH = 60;

    /**
     * Column length for the consumer name.
     */
    public static final int CONSUMER_LENGTH = 60;

    /**
     * Organization the event was processed under: part of the primary key.
     */
    @Id
    @Column(name = "organization_id", nullable = false)
    private UUID organizationId;

    /**
     * Consumer that processed the event, for example {@code accounting-events}:
     * part of the primary key.
     */
    @Id
    @Column(name = "consumer", nullable = false, length = CONSUMER_LENGTH)
    private String consumer;

    /**
     * The {@code eventId} of the command/event already processed: part of the
     * primary key. A concurrent duplicate insert hits the constraint (KD7).
     */
    @Id
    @Column(name = "event_id", nullable = false)
    private UUID eventId;

    /**
     * Domain command/event type this row recorded, for observability.
     */
    @Column(name = "event_type", nullable = false, length = EVENT_TYPE_LENGTH)
    private String eventType;

    /**
     * Instant this event was marked processed.
     */
    @Column(name = "processed_at", nullable = false)
    private Instant processedAt;

    /**
     * Primary key of {@link ProcessedEventEntity}.
     */
    @Getter
    @Setter
    @NoArgsConstructor
    @AllArgsConstructor
    @EqualsAndHashCode
    public static class Key implements Serializable {

        /**
         * Serial version UID.
         */
        private static final long serialVersionUID = 1L;

        /**
         * Organization the event was processed under.
         */
        private UUID organizationId;

        /**
         * Consumer that processed the event.
         */
        private String consumer;

        /**
         * The {@code eventId} of the processed event.
         */
        private UUID eventId;
    }
}
