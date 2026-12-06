package com.utn.socialnotifications.notifications.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Entity tracking dispatched reminders to guarantee business idempotency.
 */
@Entity
@Table(
        name = "reminder_dispatch_log",
        uniqueConstraints = {
                @UniqueConstraint(name = "uq_student_event", columnNames = {"student_id", "event_type"})
        }
)
public class ReminderDispatchLog {

    /** Maximum length for event_type column. */
    private static final int EVENT_TYPE_LENGTH = 64;

    /** Primary key identifier. */
    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    /** Target student identifier. */
    @Column(name = "student_id", nullable = false, updatable = false)
    private UUID studentId;

    /** Dispatched reminder event type. */
    @Enumerated(EnumType.STRING)
    @Column(name = "event_type", nullable = false, updatable = false, length = EVENT_TYPE_LENGTH)
    private ReminderEventType eventType;

    /** Timestamp when the notification was dispatched. */
    @Column(name = "sent_at", nullable = false, updatable = false)
    private Instant sentAt;

    /**
     * Default constructor required by JPA.
     */
    protected ReminderDispatchLog() {
        // Required by JPA.
    }

    /**
     * Creates a new reminder dispatch log entry.
     *
     * @param logId primary key identifier.
     * @param targetStudentId target student identifier.
     * @param reminderType dispatched event type.
     * @param dispatchTimestamp timestamp when the reminder was sent.
     */
    public ReminderDispatchLog(final UUID logId,
                               final UUID targetStudentId,
                               final ReminderEventType reminderType,
                               final Instant dispatchTimestamp) {
        this.id = Objects.requireNonNull(logId, "logId must not be null");
        this.studentId = Objects.requireNonNull(targetStudentId, "targetStudentId must not be null");
        this.eventType = Objects.requireNonNull(reminderType, "reminderType must not be null");
        this.sentAt = Objects.requireNonNull(dispatchTimestamp, "dispatchTimestamp must not be null");
    }

    /**
     * Gets the log identifier.
     *
     * @return log UUID.
     */
    public UUID getId() {
        return id;
    }

    /**
     * Gets the target student identifier.
     *
     * @return student UUID.
     */
    public UUID getStudentId() {
        return studentId;
    }

    /**
     * Gets the reminder event type.
     *
     * @return event type enum.
     */
    public ReminderEventType getEventType() {
        return eventType;
    }

    /**
     * Gets the dispatch timestamp.
     *
     * @return sent timestamp.
     */
    public Instant getSentAt() {
        return sentAt;
    }

    @Override
    public final boolean equals(final Object other) {
        if (this == other) {
            return true;
        }
        if (other == null || getClass() != other.getClass()) {
            return false;
        }
        final ReminderDispatchLog that = (ReminderDispatchLog) other;
        return Objects.equals(id, that.id);
    }

    @Override
    public final int hashCode() {
        return Objects.hashCode(id);
    }

    @Override
    public final String toString() {
        return "ReminderDispatchLog{id=" + id
                + ", studentId=" + studentId
                + ", eventType=" + eventType
                + ", sentAt=" + sentAt + "}";
    }
}
