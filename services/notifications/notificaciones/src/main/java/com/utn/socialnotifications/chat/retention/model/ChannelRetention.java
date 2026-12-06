package com.utn.socialnotifications.chat.retention.model;

import com.utn.socialnotifications.chat.model.RetentionClass;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.Period;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.UUID;

/**
 * Tracks the lifecycle and conservation period of an academic chat channel (HU 5/2 - T01, RF-CHT-08).
 *
 * <p>Only channels of class {@link RetentionClass#ACADEMIC} may have a retention record (BR-02).
 * State transitions are strictly governed by domain rules (BR-03):
 * {@code VIGENTE -> PENDIENTE_DE_DECISION -> EXTENDIDO | ANONIMIZADO}, and {@code EXTENDIDO -> VIGENTE}
 * when a new retention period is registered.</p>
 */
@Entity
@Table(name = "chat_channel_retention")
@SuppressWarnings({"PMD.CommentSize", "PMD.NullAssignment", "checkstyle:DesignForExtension"})
public class ChannelRetention {

    /** Maximum column length for enums and period strings. */
    private static final int STRING_COLUMN_LENGTH = 40;

    /** Unique channel identifier, serving as primary key (BR-04). */
    @Id
    @Column(name = "channel_id", nullable = false, updatable = false)
    private UUID channelId;

    /** Course identifier. */
    @Column(name = "course_id", nullable = false, updatable = false)
    private UUID courseId;

    /** Type of academic channel (STUDENT_TEACHER or TEACHER_TEACHER). */
    @Enumerated(EnumType.STRING)
    @Column(name = "channel_type", nullable = false, length = STRING_COLUMN_LENGTH, updatable = false)
    private ChannelRetentionType channelType;

    /** Timestamp when the course was archived. */
    @Column(name = "course_archived_at", nullable = false, updatable = false)
    private Instant courseArchivedAt;

    /** Timestamp when retention conservation started. */
    @Column(name = "retention_started_at", nullable = false)
    private Instant retentionStartedAt;

    /** Timestamp when the current retention period expires. */
    @Column(name = "retention_expires_at", nullable = false)
    private Instant retentionExpiresAt;

    /** Current lifecycle status. */
    @Enumerated(EnumType.STRING)
    @Column(name = "retention_status", nullable = false, length = STRING_COLUMN_LENGTH)
    private RetentionStatus retentionStatus;

    /** Configured retention period expression (e.g. "P5Y", BR-01). */
    @Column(name = "retention_period", nullable = false, length = STRING_COLUMN_LENGTH)
    private String retentionPeriod;

    /** Whether pre-expiration warning has already been dispatched (BR-02). */
    @Column(name = "warning_sent", nullable = false)
    private boolean warningSent;

    /** Timestamp when the pre-expiration warning was dispatched. */
    @Column(name = "warning_sent_at")
    private Instant warningSentAt;

    /** Timestamp when admin resolution was registered. */
    @Column(name = "decision_at")
    private Instant decisionAt;

    /** Identifier of administrator who registered the decision. */
    @Column(name = "decision_by")
    private UUID decisionBy;

    /** Protected constructor for JPA. */
    protected ChannelRetention() {
        // Required by JPA.
    }

    /**
     * Primary constructor with validation of ACADEMIC retention class (BR-01, BR-02).
     *
     * @param targetChannelId unique channel identifier.
     * @param targetCourseId associated course identifier.
     * @param targetChannelType academic channel type.
     * @param archivedAt when the course was archived and retention started.
     * @param expiresAt when retention expires.
     * @param targetPeriod configured period string (e.g. "P5Y").
     * @param targetRetentionClass actual retention class of the channel.
     */
    public ChannelRetention(final UUID targetChannelId,
                            final UUID targetCourseId,
                            final ChannelRetentionType targetChannelType,
                            final Instant archivedAt,
                            final Instant expiresAt,
                            final String targetPeriod,
                            final RetentionClass targetRetentionClass) {
        if (targetRetentionClass != RetentionClass.ACADEMIC) {
            throw new InvalidRetentionChannelException(targetChannelId, targetRetentionClass);
        }
        this.channelId = Objects.requireNonNull(targetChannelId, "channelId must not be null");
        this.courseId = Objects.requireNonNull(targetCourseId, "courseId must not be null");
        this.channelType = Objects.requireNonNull(targetChannelType, "channelType must not be null");
        this.courseArchivedAt = Objects.requireNonNull(archivedAt, "courseArchivedAt must not be null");
        this.retentionStartedAt = archivedAt;
        this.retentionExpiresAt = Objects.requireNonNull(expiresAt, "retentionExpiresAt must not be null");
        this.retentionPeriod = Objects.requireNonNull(targetPeriod, "retentionPeriod must not be null");
        this.retentionStatus = RetentionStatus.VIGENTE;
    }

    /**
     * Transitions from {@link RetentionStatus#VIGENTE} to {@link RetentionStatus#PENDIENTE_DE_DECISION}.
     *
     * @throws InvalidRetentionStateTransitionException if not currently VIGENTE.
     */
    public void markPendingDecision() {
        if (this.retentionStatus != RetentionStatus.VIGENTE) {
            throw new InvalidRetentionStateTransitionException(this.channelId, this.retentionStatus,
                    RetentionStatus.PENDIENTE_DE_DECISION);
        }
        this.retentionStatus = RetentionStatus.PENDIENTE_DE_DECISION;
    }

    /**
     * Transitions from {@link RetentionStatus#PENDIENTE_DE_DECISION} to {@link RetentionStatus#EXTENDIDO}.
     *
     * @throws InvalidRetentionStateTransitionException if not currently PENDIENTE_DE_DECISION.
     */
    public void markExtended() {
        if (this.retentionStatus != RetentionStatus.PENDIENTE_DE_DECISION) {
            throw new InvalidRetentionStateTransitionException(this.channelId, this.retentionStatus,
                    RetentionStatus.EXTENDIDO);
        }
        this.retentionStatus = RetentionStatus.EXTENDIDO;
    }

    /**
     * Transitions from {@link RetentionStatus#PENDIENTE_DE_DECISION} to {@link RetentionStatus#EXTENDIDO}
     * while updating extension period and expiration instant (HU 5/2 - T07).
     *
     * @param newPeriod updated retention period string (e.g. "P1Y", "P5Y").
     * @param newExpiresAt updated expiration instant.
     * @throws InvalidRetentionStateTransitionException if not currently PENDIENTE_DE_DECISION.
     */
    public void markExtended(final String newPeriod, final Instant newExpiresAt) {
        markExtended();
        if (newPeriod != null) {
            this.retentionPeriod = newPeriod;
        }
        if (newExpiresAt != null) {
            this.retentionExpiresAt = newExpiresAt;
        }
        this.warningSent = false;
        this.warningSentAt = null;
    }

    /**
     * Records administrative decision metadata (HU 5/2 - T07).
     *
     * @param at decision timestamp.
     * @param by administrator identifier.
     */
    public void recordDecision(final Instant at, final UUID by) {
        this.decisionAt = Objects.requireNonNull(at, "decisionAt must not be null");
        this.decisionBy = Objects.requireNonNull(by, "decisionBy must not be null");
    }

    /**
     * Registers a new extension period, transitioning from {@link RetentionStatus#EXTENDIDO} to
     * {@link RetentionStatus#VIGENTE}.
     *
     * @param newPeriod updated retention period string.
     * @param newExpiresAt updated expiration instant.
     * @throws InvalidRetentionStateTransitionException if not currently EXTENDIDO.
     */
    public void registerNewPeriod(final String newPeriod, final Instant newExpiresAt) {
        if (this.retentionStatus != RetentionStatus.EXTENDIDO) {
            throw new InvalidRetentionStateTransitionException(this.channelId, this.retentionStatus,
                    RetentionStatus.VIGENTE);
        }
        this.retentionPeriod = Objects.requireNonNull(newPeriod, "newPeriod must not be null");
        this.retentionExpiresAt = Objects.requireNonNull(newExpiresAt, "newExpiresAt must not be null");
        this.retentionStatus = RetentionStatus.VIGENTE;
        this.warningSent = false;
        this.warningSentAt = null;
    }

    /**
     * Marks pre-expiration warning as dispatched (BR-02).
     *
     * @param timestamp warning dispatch timestamp.
     */
    public void markWarningSent(final Instant timestamp) {
        this.warningSent = true;
        this.warningSentAt = Objects.requireNonNull(timestamp, "timestamp must not be null");
    }

    /**
     * Determines whether the channel is currently within its pre-expiration warning window
     * based on its expiration date minus the warning window (PAR-17).
     *
     * <p>A channel is due for warning when:
     * {@code retentionExpiresAt - warningWindow <= now < retentionExpiresAt}.</p>
     *
     * @param now current instant.
     * @param warningWindow warning window duration (e.g. 90 days).
     * @return true if pre-warning should be emitted for this channel.
     */
    public boolean isDueForWarning(final Instant now, final Period warningWindow) {
        if (this.retentionStatus != RetentionStatus.VIGENTE || this.warningSent) {
            return false;
        }
        if (now == null || warningWindow == null || this.retentionExpiresAt == null) {
            return false;
        }
        final Instant warningStartsAt = this.retentionExpiresAt.atZone(ZoneOffset.UTC)
                .minus(warningWindow).toInstant();
        return !now.isBefore(warningStartsAt) && now.isBefore(this.retentionExpiresAt);
    }

    /**
     * Transitions from {@link RetentionStatus#PENDIENTE_DE_DECISION} to {@link RetentionStatus#ANONIMIZADO}.
     *
     * @throws InvalidRetentionStateTransitionException if not currently PENDIENTE_DE_DECISION.
     */
    public void markAnonymized() {
        if (this.retentionStatus != RetentionStatus.PENDIENTE_DE_DECISION) {
            throw new InvalidRetentionStateTransitionException(this.channelId, this.retentionStatus,
                    RetentionStatus.ANONIMIZADO);
        }
        this.retentionStatus = RetentionStatus.ANONIMIZADO;
    }

    /**
     * Gets the channel identifier.
     *
     * @return channel UUID.
     */
    public UUID getChannelId() {
        return channelId;
    }

    /**
     * Gets the course identifier.
     *
     * @return course UUID.
     */
    public UUID getCourseId() {
        return courseId;
    }

    /**
     * Gets the channel type under retention.
     *
     * @return channel retention type.
     */
    public ChannelRetentionType getChannelType() {
        return channelType;
    }

    /**
     * Gets the course archive timestamp.
     *
     * @return archived instant.
     */
    public Instant getCourseArchivedAt() {
        return courseArchivedAt;
    }

    /**
     * Gets the timestamp when retention started.
     *
     * @return retention start instant.
     */
    public Instant getRetentionStartedAt() {
        return retentionStartedAt;
    }

    /**
     * Gets the current retention expiration timestamp.
     *
     * @return expiration instant.
     */
    public Instant getRetentionExpiresAt() {
        return retentionExpiresAt;
    }

    /**
     * Gets the current retention status.
     *
     * @return retention lifecycle status.
     */
    public RetentionStatus getRetentionStatus() {
        return retentionStatus;
    }

    /**
     * Gets the retention period expression (e.g. "P5Y").
     *
     * @return period string.
     */
    public String getRetentionPeriod() {
        return retentionPeriod;
    }

    /**
     * Checks if the channel is currently under active retention protection.
     *
     * @return true if status is VIGENTE, PENDIENTE_DE_DECISION, or EXTENDIDO.
     */
    public boolean hasActiveRetention() {
        return retentionStatus == RetentionStatus.VIGENTE
                || retentionStatus == RetentionStatus.PENDIENTE_DE_DECISION
                || retentionStatus == RetentionStatus.EXTENDIDO;
    }

    /**
     * Checks if pre-expiration warning has already been dispatched (BR-02).
     *
     * @return true if warning was dispatched.
     */
    public boolean isWarningSent() {
        return warningSent;
    }

    /**
     * Gets timestamp when pre-expiration warning was dispatched.
     *
     * @return warning dispatch timestamp, or null if not yet dispatched.
     */
    public Instant getWarningSentAt() {
        return warningSentAt;
    }

    /**
     * Gets timestamp when admin resolution was registered.
     *
     * @return decision timestamp, or null if not resolved yet.
     */
    public Instant getDecisionAt() {
        return decisionAt;
    }

    /**
     * Gets identifier of administrator who registered the decision.
     *
     * @return decision admin user ID, or null if not resolved yet.
     */
    public UUID getDecisionBy() {
        return decisionBy;
    }

    /**
     * Compares equality based on channel identifier.
     *
     * @param other target object.
     * @return true if equal.
     */
    @Override
    public boolean equals(final Object other) {
        return this == other || (other instanceof ChannelRetention that && Objects.equals(channelId, that.channelId));
    }

    /**
     * Generates hash code based on channel identifier.
     *
     * @return hash code.
     */
    @Override
    public int hashCode() {
        return Objects.hash(channelId);
    }
}
