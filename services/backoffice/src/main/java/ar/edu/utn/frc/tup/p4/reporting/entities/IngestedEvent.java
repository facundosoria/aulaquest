package ar.edu.utn.frc.tup.p4.reporting.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;


/**
 * Event accepted from another team's topic (S7, HU08). Append-only: rows are
 * only inserted, the table rejects UPDATE and DELETE (V15 trigger), and
 * Hibernate never issues an update for it.
 */
@Entity
@Immutable
@Table(
        name = "ingested_event",
        schema = "reporting",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_ingested_event_org_topic_event",
                columnNames = {"organization_id", "topic", "event_id"}))
@Getter
@Setter
@NoArgsConstructor
public class IngestedEvent {

    /** Column length of the envelope identifiers (eventId, eventType, producer). */
    private static final int ENVELOPE_FIELD_LENGTH = 100;

    /** Column length of the source team code. */
    private static final int SOURCE_TEAM_LENGTH = 50;

    /** Column length of the topic name. */
    private static final int TOPIC_LENGTH = 150;

    /** Unique identifier of the row. */
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    /** eventId carried by the envelope. */
    @Column(name = "event_id", nullable = false, length = ENVELOPE_FIELD_LENGTH)
    private String eventId;

    /** Organization that owns the event. */
    @Column(name = "organization_id", nullable = false)
    private UUID organizationId;

    /** Team that published the event, e.g. T02 or T03. */
    @Column(name = "source_team", nullable = false, length = SOURCE_TEAM_LENGTH)
    private String sourceTeam;

    /** Topic the event was read from. */
    @Column(name = "topic", nullable = false, length = TOPIC_LENGTH)
    private String topic;

    /** eventType carried by the envelope. */
    @Column(name = "event_type", nullable = false, length = ENVELOPE_FIELD_LENGTH)
    private String eventType;

    /** producer carried by the envelope. */
    @Column(name = "producer", nullable = false, length = ENVELOPE_FIELD_LENGTH)
    private String producer;

    /** Envelope timestamp, set by the producer. */
    @Column(name = "occurred_at", nullable = false)
    private OffsetDateTime occurredAt;

    /** Instant the Backoffice consumer accepted the event. */
    @Column(name = "received_at", nullable = false)
    private OffsetDateTime receivedAt;

    // No columnDefinition: see GlobalParameter#value, JdbcTypeCode already
    // picks jsonb on Postgres and JSON on H2.
    /** Raw envelope payload as JSON text, kept as received. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "payload")
    private String payload;

    /**
     * Stamps the reception instant in UTC when the recorder did not set one.
     * The column default only covers plain SQL inserts, not the JPA ones.
     */
    @PrePersist
    void stampReceivedAt() {
        if (receivedAt == null) {
            receivedAt = OffsetDateTime.now(ZoneOffset.UTC);
        }
    }
}
