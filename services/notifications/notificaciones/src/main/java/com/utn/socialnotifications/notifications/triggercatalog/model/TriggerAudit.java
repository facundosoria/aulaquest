package com.utn.socialnotifications.notifications.triggercatalog.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import org.hibernate.annotations.Immutable;

/**
 * Append-only audit record for catalog mutations.
 *
 * <p>Maps to table {@code trigger_catalog_audit} created by migration
 * {@code V6__notification_trigger_catalog.sql}. Rows are never updated or
 * deleted: {@code @Immutable} blocks the application layer and the migration
 * installs a {@code BEFORE UPDATE OR DELETE} plpgsql trigger for the database.
 */
@SuppressWarnings("PMD.CommentSize")
@Immutable
@Entity
@Table(name = "trigger_catalog_audit")
public class TriggerAudit {

    /** Action recorded when a catalog entry is created. */
    public static final String ACTION_CREATE = "CREATE";

    /** Action recorded when a catalog entry is updated. */
    public static final String ACTION_UPDATE = "UPDATE";

    /** Sequence-backed audit row identifier. */
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id", nullable = false, updatable = false)
    private Long id;

    /** Trigger business key the audit row refers to. */
    @Column(name = "trigger_id", nullable = false, updatable = false)
    private String triggerId;

    /** Mutation kind: {@value #ACTION_CREATE} or {@value #ACTION_UPDATE}. */
    @Column(name = "action", nullable = false, updatable = false)
    private String action;

    /** Gateway subject id of the admin that performed the mutation. */
    @Column(name = "admin_id", nullable = false, updatable = false)
    private String adminId;

    /** Human-readable justification; mandatory and non-blank. */
    @Column(name = "reason", nullable = false, updatable = false)
    private String reason;

    /** JSON snapshot of the state before the mutation, when one exists. */
    @Column(name = "previous_snapshot", updatable = false, columnDefinition = "TEXT")
    private String previousSnapshot;

    /** JSON snapshot of the state after the mutation. */
    @Column(name = "new_snapshot", nullable = false, updatable = false, columnDefinition = "TEXT")
    private String newSnapshot;

    /** When the mutation was recorded. */
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /**
     * Required by JPA.
     */
    protected TriggerAudit() {
        // Required by JPA.
    }

    /**
     * Creates an audit record.
     *
     * @param auditTriggerId trigger business key.
     * @param auditAction mutation kind.
     * @param auditAdminId admin subject id.
     * @param auditReason mutation justification.
     * @param auditPreviousSnapshot prior state JSON, may be null.
     * @param auditNewSnapshot new state JSON.
     * @param auditCreatedAt mutation timestamp.
     */
    public TriggerAudit(final String auditTriggerId,
                        final String auditAction,
                        final String auditAdminId,
                        final String auditReason,
                        final String auditPreviousSnapshot,
                        final String auditNewSnapshot,
                        final Instant auditCreatedAt) {
        this.triggerId = auditTriggerId;
        this.action = auditAction;
        this.adminId = auditAdminId;
        this.reason = auditReason;
        this.previousSnapshot = auditPreviousSnapshot;
        this.newSnapshot = auditNewSnapshot;
        this.createdAt = auditCreatedAt;
    }

    /**
     * Gets the audit row identifier.
     *
     * @return audit row identifier.
     */
    public Long getId() {
        return id;
    }

    /**
     * Gets the trigger business key.
     *
     * @return trigger business key.
     */
    public String getTriggerId() {
        return triggerId;
    }

    /**
     * Gets the mutation kind.
     *
     * @return mutation kind.
     */
    public String getAction() {
        return action;
    }

    /**
     * Gets the admin subject id.
     *
     * @return admin subject id.
     */
    public String getAdminId() {
        return adminId;
    }

    /**
     * Gets the mutation justification.
     *
     * @return mutation justification.
     */
    public String getReason() {
        return reason;
    }

    /**
     * Gets the prior state JSON.
     *
     * @return prior state JSON, or null for creates.
     */
    public String getPreviousSnapshot() {
        return previousSnapshot;
    }

    /**
     * Gets the new state JSON.
     *
     * @return new state JSON.
     */
    public String getNewSnapshot() {
        return newSnapshot;
    }

    /**
     * Gets the mutation timestamp.
     *
     * @return mutation timestamp.
     */
    public Instant getCreatedAt() {
        return createdAt;
    }
}
