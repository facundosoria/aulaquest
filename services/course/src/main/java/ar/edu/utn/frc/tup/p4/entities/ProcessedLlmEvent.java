package ar.edu.utn.frc.tup.p4.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

/**
 * Idempotency record of an event consumed from llm.events. An event whose id is
 * already here is not applied again.
 */
@Entity
@Table(name = "processed_llm_event")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class ProcessedLlmEvent {

    /** Maximum length of the stored event type. */
    public static final int MAX_EVENT_TYPE_LENGTH = 64;

    /** Identifier of the consumed event. */
    @Id
    @Column(name = "event_id", nullable = false)
    private UUID eventId;

    /** Event type that was applied. */
    @Column(name = "event_type", nullable = false, length = MAX_EVENT_TYPE_LENGTH)
    private String eventType;

    /** Moment the event was applied. */
    @Column(name = "processed_at", nullable = false)
    private Instant processedAt;
}
