package com.utn.socialnotifications.chat.retention.model;

import com.utn.socialnotifications.chat.model.RetentionClass;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.hibernate.annotations.Generated;
import org.hibernate.generator.EventType;

/**
 * Represents an aggregated retention batch grouping channels or interactions of the same course and regime (HU 5/5 - T01).
 *
 * <p>Identified by a deterministic UUID derived from course identifier and retention class.</p>
 */
@Entity
@Table(name = "chat_retention_batch")
@SuppressWarnings({"PMD.CommentSize", "checkstyle:DesignForExtension"})
public class RetentionBatch {

    /** Maximum column length for string identifiers and enums. */
    private static final int STRING_COLUMN_LENGTH = 40;

    /** Maximum column length for extension reason. */
    private static final int REASON_MAX_LENGTH = 1000;

    /** Unique primary key identifier of the retention batch (immutable after creation). */
    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    /** Associated course identifier (immutable after creation). */
    @Column(name = "course_id", nullable = false, updatable = false)
    private UUID courseId;

    /** Owning organization, derived by the database from the projected course. */
    @Column(name = "organization_id", insertable = false, updatable = false)
    @Generated(event = EventType.INSERT)
    private UUID organizationId;

    /** Retention class: ACADEMIC or AI (immutable after creation). */
    @Enumerated(EnumType.STRING)
    @Column(name = "retention_class", nullable = false, length = STRING_COLUMN_LENGTH, updatable = false)
    private RetentionClass retentionClass;

    /** Channel type or descriptive category (e.g. STUDENT_TEACHER, TEACHER_TEACHER, AI). */
    @Column(name = "channel_type", nullable = false, length = STRING_COLUMN_LENGTH)
    private String channelType;

    /** Expiration timestamp when retention period ends. */
    @Column(name = "retention_until", nullable = false)
    private Instant retentionUntil;

    /** Current lifecycle state of the batch. */
    @Enumerated(EnumType.STRING)
    @Column(name = "state", nullable = false, length = STRING_COLUMN_LENGTH)
    private RetentionStatus state;

    /** Timestamp since when the batch has been waiting in PENDIENTE_DE_DECISION. */
    @Column(name = "pending_since")
    private Instant pendingSince;

    /** Identifier of administrator who resolved this batch. */
    @Column(name = "decided_by")
    private UUID decidedBy;

    /** Timestamp when resolution decision occurred. */
    @Column(name = "decided_at")
    private Instant decidedAt;

    /** Decision action taken on this batch. */
    @Enumerated(EnumType.STRING)
    @Column(name = "decision", length = STRING_COLUMN_LENGTH)
    private RetentionDecisionAction decision;

    /** Justification or motivation for resolution. */
    @Column(name = "reason", length = REASON_MAX_LENGTH)
    private String reason;

    /** New expiration timestamp if extended. */
    @Column(name = "new_retention_until")
    private Instant newRetentionUntil;

    /** Creation timestamp. */
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /** Last update timestamp. */
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /** Protected constructor for JPA. */
    protected RetentionBatch() {
        // Required by JPA.
    }

    /**
     * Primary constructor.
     *
     * @param targetCourseId course identifier.
     * @param targetRetentionClass retention class (ACADEMIC or AI).
     * @param targetChannelType channel type description.
     * @param until expiration timestamp.
     * @param initialState initial retention lifecycle state.
     * @param initialPendingSince optional pending since timestamp.
     * @param timestamp creation and update instant.
     */
    @SuppressWarnings("checkstyle:ParameterNumber")
    public RetentionBatch(
            final UUID targetCourseId,
            final RetentionClass targetRetentionClass,
            final String targetChannelType,
            final Instant until,
            final RetentionStatus initialState,
            final Instant initialPendingSince,
            final Instant timestamp) {
        this.courseId = Objects.requireNonNull(targetCourseId, "targetCourseId must not be null");
        this.retentionClass = Objects.requireNonNull(targetRetentionClass, "targetRetentionClass must not be null");
        this.id = generateBatchId(targetCourseId, targetRetentionClass);
        this.channelType = Objects.requireNonNull(targetChannelType, "targetChannelType must not be null");
        this.retentionUntil = Objects.requireNonNull(until, "until must not be null");
        this.state = Objects.requireNonNull(initialState, "initialState must not be null");
        this.pendingSince = initialPendingSince;
        final Instant effectiveTime = timestamp != null ? timestamp : Instant.now();
        this.createdAt = effectiveTime;
        this.updatedAt = effectiveTime;
    }

    /**
     * Generates a deterministic batch UUID based on course ID and retention class.
     *
     * @param courseId course identifier.
     * @param retentionClass retention class.
     * @return deterministic UUID.
     */
    public static UUID generateBatchId(final UUID courseId, final RetentionClass retentionClass) {
        Objects.requireNonNull(courseId, "courseId must not be null");
        Objects.requireNonNull(retentionClass, "retentionClass must not be null");
        final String seed = "retention-batch:" + courseId + ":" + retentionClass.name();
        return UUID.nameUUIDFromBytes(seed.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Transitions this batch to {@link RetentionStatus#PENDIENTE_DE_DECISION}.
     *
     * @param now current instant.
     */
    public void markPendingDecision(final Instant now) {
        this.state = RetentionStatus.PENDIENTE_DE_DECISION;
        if (this.pendingSince == null) {
            this.pendingSince = (now != null) ? now : Instant.now();
        }
        this.updatedAt = (now != null) ? now : Instant.now();
    }

    /**
     * Transitions this batch to {@link RetentionStatus#VIGENTE} with a new expiration date and audit information (HU 5/5 - T02).
     *
     * @param updatedUntil updated expiration instant.
     * @param adminUserId administrator identifier.
     * @param extensionReason justification for the extension.
     * @param now decision execution instant.
     */
    public void markExtended(
            final Instant updatedUntil,
            final UUID adminUserId,
            final String extensionReason,
            final Instant now) {
        this.state = RetentionStatus.VIGENTE;
        this.retentionUntil = Objects.requireNonNull(updatedUntil, "updatedUntil must not be null");
        this.pendingSince = null;
        this.decidedBy = adminUserId;
        final Instant effectiveNow = (now != null) ? now : Instant.now();
        this.decidedAt = effectiveNow;
        this.decision = RetentionDecisionAction.EXTENDED;
        this.reason = extensionReason;
        this.newRetentionUntil = updatedUntil;
        this.updatedAt = effectiveNow;
    }

    /**
     * Transitions this batch to {@link RetentionStatus#VIGENTE} with a new expiration date.
     *
     * @param untilTimestamp updated expiration instant.
     * @param now decision execution instant.
     */
    public void markExtended(final Instant untilTimestamp, final Instant now) {
        markExtended(untilTimestamp, null, null, now);
    }

    /**
     * Transitions this batch to {@link RetentionStatus#ANONIMIZACION_EN_CURSO} (HU 5/5 - T03).
     *
     * @param adminUserId administrator identifier.
     * @param anonymizationReason justification for requesting anonymization.
     * @param now decision execution instant.
     */
    public void markAnonymizationRequested(
            final UUID adminUserId,
            final String anonymizationReason,
            final Instant now) {
        this.state = RetentionStatus.ANONIMIZACION_EN_CURSO;
        this.pendingSince = null;
        this.decidedBy = adminUserId;
        final Instant effectiveNow = (now != null) ? now : Instant.now();
        this.decidedAt = effectiveNow;
        this.decision = RetentionDecisionAction.ANONYMIZATION_REQUESTED;
        this.reason = anonymizationReason;
        this.updatedAt = effectiveNow;
    }

    /**
     * Transitions this batch to {@link RetentionStatus#ANONIMIZADO}.
     *
     * @param now decision execution instant.
     */
    public void markAnonymized(final Instant now) {
        this.state = RetentionStatus.ANONIMIZADO;
        this.updatedAt = (now != null) ? now : Instant.now();
    }

    /**
     * Gets unique batch identifier.
     *
     * @return UUID primary key.
     */
    public UUID getId() {
        return id;
    }

    /**
     * Gets associated course identifier.
     *
     * @return course UUID.
     */
    public UUID getCourseId() {
        return courseId;
    }

    /**
     * Gets the owning organization.
     *
     * @return organization identifier.
     */
    public UUID getOrganizationId() {
        return organizationId;
    }

    /**
     * Gets retention class.
     *
     * @return retention class enum.
     */
    public RetentionClass getRetentionClass() {
        return retentionClass;
    }

    /**
     * Gets channel type description.
     *
     * @return channel type string.
     */
    public String getChannelType() {
        return channelType;
    }

    /**
     * Sets channel type description.
     *
     * @param newChannelType channel type string.
     */
    public void setChannelType(final String newChannelType) {
        this.channelType = newChannelType;
    }

    /**
     * Gets retention expiration instant.
     *
     * @return expiration timestamp.
     */
    public Instant getRetentionUntil() {
        return retentionUntil;
    }

    /**
     * Sets retention expiration instant.
     *
     * @param newUntil expiration timestamp.
     */
    public void setRetentionUntil(final Instant newUntil) {
        this.retentionUntil = newUntil;
    }

    /**
     * Gets current lifecycle state.
     *
     * @return retention status enum.
     */
    public RetentionStatus getState() {
        return state;
    }

    /**
     * Gets timestamp since when this batch is awaiting decision.
     *
     * @return pending since instant.
     */
    public Instant getPendingSince() {
        return pendingSince;
    }

    /**
     * Sets pending since timestamp.
     *
     * @param newPendingSince pending since instant.
     */
    public void setPendingSince(final Instant newPendingSince) {
        this.pendingSince = newPendingSince;
    }

    /**
     * Gets batch creation instant.
     *
     * @return creation timestamp.
     */
    public Instant getCreatedAt() {
        return createdAt;
    }

    /**
     * Gets last update instant.
     *
     * @return update timestamp.
     */
    public Instant getUpdatedAt() {
        return updatedAt;
    }

    /**
     * Gets administrator user identifier who resolved the batch.
     *
     * @return admin UUID or null if pending.
     */
    public UUID getDecidedBy() {
        return decidedBy;
    }

    /**
     * Sets administrator user identifier.
     *
     * @param adminId admin UUID.
     */
    public void setDecidedBy(final UUID adminId) {
        this.decidedBy = adminId;
    }

    /**
     * Gets resolution instant.
     *
     * @return resolution instant or null if pending.
     */
    public Instant getDecidedAt() {
        return decidedAt;
    }

    /**
     * Sets resolution instant.
     *
     * @param resolvedAt resolution instant.
     */
    public void setDecidedAt(final Instant resolvedAt) {
        this.decidedAt = resolvedAt;
    }

    /**
     * Gets decision action taken.
     *
     * @return decision action or null if pending.
     */
    public RetentionDecisionAction getDecision() {
        return decision;
    }

    /**
     * Sets decision action taken.
     *
     * @param decisionAction decision action enum.
     */
    public void setDecision(final RetentionDecisionAction decisionAction) {
        this.decision = decisionAction;
    }

    /**
     * Gets justification reason for the decision.
     *
     * @return reason string.
     */
    public String getReason() {
        return reason;
    }

    /**
     * Sets justification reason.
     *
     * @param decisionReason reason string.
     */
    public void setReason(final String decisionReason) {
        this.reason = decisionReason;
    }

    /**
     * Gets new expiration instant.
     *
     * @return new retention until timestamp.
     */
    public Instant getNewRetentionUntil() {
        return newRetentionUntil;
    }

    /**
     * Sets new expiration instant.
     *
     * @param newUntil new expiration timestamp.
     */
    public void setNewRetentionUntil(final Instant newUntil) {
        this.newRetentionUntil = newUntil;
    }

    /**
     * Compares equality based on batch ID.
     *
     * @param other candidate object.
     * @return true if equal.
     */
    @Override
    public boolean equals(final Object other) {
        return this == other || (other instanceof RetentionBatch that && Objects.equals(id, that.id));
    }

    /**
     * Generates hash code based on batch ID.
     *
     * @return hash code.
     */
    @Override
    public int hashCode() {
        return Objects.hash(id);
    }
}
