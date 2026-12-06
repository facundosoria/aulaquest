package com.utn.socialnotifications.notifications.iagovernance.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Bus event already processed by the IA governance consumers.
 *
 * <p>It is separate from the shared {@code processed_events} table: that one keys only
 * by event id, so two consumer groups reading the same event would suppress each other. Keeping this
 * row here makes IA governance independent from other consumers.</p>
 */
@Entity
@Table(name = "ia_governance_processed_event")
@SuppressWarnings("PMD.CommentSize")
public class IaGovernanceProcessedEvent {

    /** Event identifier, the idempotency key. */
    @Id
    @Column(name = "event_id", nullable = false, updatable = false)
    private UUID eventId;

    /** Moment the event was processed. */
    @Column(name = "processed_at", nullable = false)
    private Instant processedAt;

    /**
     * Required by JPA.
     */
    protected IaGovernanceProcessedEvent() {
        // Required by JPA.
    }

    /**
     * Creates a processed event row.
     *
     * @param processedEventId event identifier.
     * @param processedTimestamp processing timestamp.
     */
    public IaGovernanceProcessedEvent(final UUID processedEventId, final Instant processedTimestamp) {
        this.eventId = Objects.requireNonNull(processedEventId, "processedEventId must not be null");
        this.processedAt = Objects.requireNonNull(processedTimestamp, "processedTimestamp must not be null");
    }

    /**
     * Gets the event identifier.
     *
     * @return event identifier.
     */
    public UUID getEventId() {
        return eventId;
    }

    /**
     * Gets the processing timestamp.
     *
     * @return processing timestamp.
     */
    public Instant getProcessedAt() {
        return processedAt;
    }
}
