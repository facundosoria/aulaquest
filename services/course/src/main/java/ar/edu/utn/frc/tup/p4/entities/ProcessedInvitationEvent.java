package ar.edu.utn.frc.tup.p4.entities;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;

/**
 * Remembers that an invitation event was applied to a roster entry, so a
 * redelivery changes nothing.
 */
@Entity
@Table(name = "processed_invitation_events")
@Getter
@NoArgsConstructor
@AllArgsConstructor
public class ProcessedInvitationEvent {

    /** Maximum allowed characters for the event type column. */
    public static final int MAX_EVENT_TYPE_LENGTH = 50;

    /** Event and roster entry the event was applied to. */
    @EmbeddedId
    private ProcessedInvitationEventId id;

    /** Kind of event that was applied. */
    @Column(name = "event_type", nullable = false, length = MAX_EVENT_TYPE_LENGTH)
    private String eventType;

    /** Moment the event was applied. */
    @Column(name = "processed_at", nullable = false)
    private Instant processedAt;
}
