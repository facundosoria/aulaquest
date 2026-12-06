package ar.edu.utn.frc.tup.p4.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

import java.io.Serializable;
import java.util.UUID;

/**
 * Identity of an invitation event already applied to a roster entry. One event
 * can carry many entries, so the event alone does not identify the effect.
 * @param eventId event that was applied
 * @param rosterEntryId roster entry it was applied to
 */
@Embeddable
public record ProcessedInvitationEventId(
        @Column(name = "event_id", nullable = false) UUID eventId,
        @Column(name = "roster_entry_id", nullable = false) UUID rosterEntryId) implements Serializable {
}
