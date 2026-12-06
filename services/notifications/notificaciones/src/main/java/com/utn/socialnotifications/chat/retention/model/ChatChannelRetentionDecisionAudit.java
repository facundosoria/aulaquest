package com.utn.socialnotifications.chat.retention.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.hibernate.annotations.Generated;
import org.hibernate.generator.EventType;

/**
 * Immutable audit record tracing administrative retention decisions (HU 5/2 - T07, BR-01, BR-02).
 *
 * <p>Persists who, when, which action, affected resource, reason, and lifecycle state changes.
 * All attributes are marked updatable = false to guarantee database immutability.</p>
 */
@Entity
@Table(name = "chat_channel_retention_decision_audit")
@SuppressWarnings("PMD.CommentSize")
public class ChatChannelRetentionDecisionAudit {

    /** Maximum column length for string codes. */
    private static final int STRING_COLUMN_LENGTH = 50;

    /** Maximum column length for affected resource URI. */
    private static final int RESOURCE_COLUMN_LENGTH = 255;

    /** Maximum column length for decision reason. */
    private static final int REASON_COLUMN_LENGTH = 1000;

    /** Unique primary key identifier of this audit row. */
    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    /** Unique correlation identifier of the administrative decision. */
    @Column(name = "decision_id", nullable = false, updatable = false)
    private UUID decisionId;

    /** Affected channel identifier. */
    @Column(name = "channel_id", nullable = false, updatable = false)
    private UUID channelId;

    /** Associated course identifier. */
    @Column(name = "course_id", nullable = false, updatable = false)
    private UUID courseId;

    /** Owning organization, derived by the database from the projected course. */
    @Column(name = "organization_id", insertable = false, updatable = false)
    @Generated(event = EventType.INSERT)
    private UUID organizationId;

    /** Administrative decision action. */
    @Enumerated(EnumType.STRING)
    @Column(name = "action", nullable = false, length = STRING_COLUMN_LENGTH, updatable = false)
    private RetentionDecisionAction action;

    /** Identifier of the administrator who executed the decision. */
    @Column(name = "responsible_user_id", nullable = false, updatable = false)
    private UUID responsibleUserId;

    /** Timestamp when the decision was executed. */
    @Column(name = "decided_at", nullable = false, updatable = false)
    private Instant decidedAt;

    /** Affected resource description. */
    @Column(name = "affected_resource", nullable = false, length = RESOURCE_COLUMN_LENGTH, updatable = false)
    private String affectedResource;

    /** Stated justification or reason for the decision. */
    @Column(name = "reason", length = REASON_COLUMN_LENGTH, updatable = false)
    private String reason;

    /** Lifecycle status before decision was executed. */
    @Enumerated(EnumType.STRING)
    @Column(name = "retention_status_before", nullable = false, length = STRING_COLUMN_LENGTH, updatable = false)
    private RetentionStatus retentionStatusBefore;

    /** Lifecycle status after decision was executed. */
    @Enumerated(EnumType.STRING)
    @Column(name = "retention_status_after", nullable = false, length = STRING_COLUMN_LENGTH, updatable = false)
    private RetentionStatus retentionStatusAfter;

    /** New expiration timestamp if extended. */
    @Column(name = "new_retention_expires_at", updatable = false)
    private Instant newRetentionExpiresAt;

    /** New period expression if extended. */
    @Column(name = "new_retention_period", length = STRING_COLUMN_LENGTH, updatable = false)
    private String newRetentionPeriod;

    /** Protected constructor for JPA. */
    protected ChatChannelRetentionDecisionAudit() {
        // Required by JPA.
    }

    /**
     * Constructs an immutable decision audit entry.
     *
     * @param targetDecisionId correlation decision UUID.
     * @param targetChannelId channel UUID.
     * @param targetCourseId course UUID.
     * @param decisionAction administrative action.
     * @param adminUserId responsible admin user UUID.
     * @param timestamp decision instant.
     * @param resource affected resource identifier.
     * @param decisionReason motivation.
     * @param statusBefore status before decision.
     * @param statusAfter status after decision.
     * @param expiresAt new expiration date if extended.
     * @param period new period expression if extended.
     */
    @SuppressWarnings("checkstyle:ParameterNumber")
    public ChatChannelRetentionDecisionAudit(
            final UUID targetDecisionId,
            final UUID targetChannelId,
            final UUID targetCourseId,
            final RetentionDecisionAction decisionAction,
            final UUID adminUserId,
            final Instant timestamp,
            final String resource,
            final String decisionReason,
            final RetentionStatus statusBefore,
            final RetentionStatus statusAfter,
            final Instant expiresAt,
            final String period) {
        this.id = UUID.randomUUID();
        this.decisionId = Objects.requireNonNull(targetDecisionId, "targetDecisionId must not be null");
        this.channelId = Objects.requireNonNull(targetChannelId, "targetChannelId must not be null");
        this.courseId = Objects.requireNonNull(targetCourseId, "targetCourseId must not be null");
        this.action = Objects.requireNonNull(decisionAction, "decisionAction must not be null");
        this.responsibleUserId = Objects.requireNonNull(adminUserId, "adminUserId must not be null");
        this.decidedAt = Objects.requireNonNull(timestamp, "timestamp must not be null");
        this.affectedResource = Objects.requireNonNull(resource, "resource must not be null");
        this.reason = decisionReason;
        this.retentionStatusBefore = Objects.requireNonNull(statusBefore, "statusBefore must not be null");
        this.retentionStatusAfter = Objects.requireNonNull(statusAfter, "statusAfter must not be null");
        this.newRetentionExpiresAt = expiresAt;
        this.newRetentionPeriod = period;
    }

    /**
     * Gets audit row identifier.
     *
     * @return audit primary key UUID.
     */
    public UUID getId() {
        return id;
    }

    /**
     * Gets decision correlation identifier.
     *
     * @return decision UUID.
     */
    public UUID getDecisionId() {
        return decisionId;
    }

    /**
     * Gets channel identifier.
     *
     * @return channel UUID.
     */
    public UUID getChannelId() {
        return channelId;
    }

    /**
     * Gets course identifier.
     *
     * @return course UUID.
     */
    public UUID getCourseId() {
        return courseId;
    }

    /**
     * Gets owning organization identifier.
     *
     * @return organization identifier.
     */
    public UUID getOrganizationId() {
        return organizationId;
    }

    /**
     * Gets administrative action.
     *
     * @return action enum.
     */
    public RetentionDecisionAction getAction() {
        return action;
    }

    /**
     * Gets responsible administrator user identifier.
     *
     * @return admin user UUID.
     */
    public UUID getResponsibleUserId() {
        return responsibleUserId;
    }

    /**
     * Gets timestamp when decision was executed.
     *
     * @return decision instant.
     */
    public Instant getDecidedAt() {
        return decidedAt;
    }

    /**
     * Gets affected resource identifier string.
     *
     * @return resource string.
     */
    public String getAffectedResource() {
        return affectedResource;
    }

    /**
     * Gets reason or motivation.
     *
     * @return reason string.
     */
    public String getReason() {
        return reason;
    }

    /**
     * Gets retention status before decision.
     *
     * @return status enum.
     */
    public RetentionStatus getRetentionStatusBefore() {
        return retentionStatusBefore;
    }

    /**
     * Gets retention status after decision.
     *
     * @return status enum.
     */
    public RetentionStatus getRetentionStatusAfter() {
        return retentionStatusAfter;
    }

    /**
     * Gets new expiration instant if extended.
     *
     * @return instant, or null if not extended.
     */
    public Instant getNewRetentionExpiresAt() {
        return newRetentionExpiresAt;
    }

    /**
     * Gets new retention period expression if extended.
     *
     * @return period string, or null if not extended.
     */
    public String getNewRetentionPeriod() {
        return newRetentionPeriod;
    }

    @Override
    public final boolean equals(final Object other) {
        return this == other || (other instanceof ChatChannelRetentionDecisionAudit that
                && Objects.equals(id, that.id));
    }

    @Override
    public final int hashCode() {
        return Objects.hash(id);
    }
}
