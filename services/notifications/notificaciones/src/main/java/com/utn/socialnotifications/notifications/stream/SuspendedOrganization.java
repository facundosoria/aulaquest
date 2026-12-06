package com.utn.socialnotifications.notifications.stream;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * An organization Users reported as suspended. It is the durable copy of what the stream registry
 * keeps in memory, so a restart of this service does not reopen the streams of a suspended tenant.
 */
@SuppressWarnings("PMD.CommentSize")
@Entity
@Table(name = "suspended_organization")
public class SuspendedOrganization {

    /** Suspended organization. */
    @Id
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    /** Moment the suspension was recorded. */
    @Column(name = "suspended_at", nullable = false)
    private Instant suspendedAt;

    /** Event that reported the suspension. */
    @Column(name = "source_event_id")
    private UUID sourceEventId;

    /**
     * Required by JPA.
     */
    protected SuspendedOrganization() {
        // Required by JPA.
    }

    /**
     * Records a suspension.
     *
     * @param suspended organization that was suspended.
     * @param recordedAt moment the suspension was recorded.
     * @param eventId event that reported it, possibly null.
     */
    public SuspendedOrganization(final UUID suspended, final Instant recordedAt, final UUID eventId) {
        this.organizationId = suspended;
        this.suspendedAt = recordedAt;
        this.sourceEventId = eventId;
    }

    /**
     * Gets the suspended organization.
     *
     * @return organization identifier.
     */
    public UUID getOrganizationId() {
        return organizationId;
    }

    /**
     * Gets the moment the suspension was recorded.
     *
     * @return suspension timestamp.
     */
    public Instant getSuspendedAt() {
        return suspendedAt;
    }

    /**
     * Gets the event that reported the suspension.
     *
     * @return event identifier, possibly null.
     */
    public UUID getSourceEventId() {
        return sourceEventId;
    }
}
