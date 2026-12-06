package com.utn.socialnotifications.notifications.category.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import org.hibernate.annotations.Immutable;

/**
 * Append-only record of one admin change to the category catalog. The table rejects updates and
 * deletes at the database level.
 */
@SuppressWarnings("PMD.CommentSize")
@Immutable
@Entity
@Table(name = "notification_category_audit")
public class NotificationCategoryAudit {

    /** Target kind of a change to a category row. */
    public static final String KIND_CATEGORY = "CATEGORY";

    /** Target kind of a change to a type mapping row. */
    public static final String KIND_TYPE_MAPPING = "TYPE_MAPPING";

    /** Action recorded when a row is created. */
    public static final String ACTION_CREATE = "CREATE";

    /** Action recorded when a row is changed. */
    public static final String ACTION_UPDATE = "UPDATE";

    /** Action recorded when a row is removed. */
    public static final String ACTION_DELETE = "DELETE";

    /** Audit row identifier. */
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id", nullable = false, updatable = false)
    private Long id;

    /** {@link #KIND_CATEGORY} or {@link #KIND_TYPE_MAPPING}. */
    @Column(name = "target_kind", nullable = false, updatable = false)
    private String targetKind;

    /** Category code or notification type that changed. */
    @Column(name = "target_key", nullable = false, updatable = false)
    private String targetKey;

    /** {@link #ACTION_CREATE}, {@link #ACTION_UPDATE} or {@link #ACTION_DELETE}. */
    @Column(name = "action", nullable = false, updatable = false)
    private String action;

    /** Admin subject id. */
    @Column(name = "admin_id", nullable = false, updatable = false)
    private String adminId;

    /** Reason the admin gave. */
    @Column(name = "reason", nullable = false, updatable = false, columnDefinition = "TEXT")
    private String reason;

    /** JSON state before the change; {@code null} on create. */
    @Column(name = "previous_snapshot", updatable = false, columnDefinition = "TEXT")
    private String previousSnapshot;

    /** JSON state after the change; {@code null} on delete. */
    @Column(name = "new_snapshot", updatable = false, columnDefinition = "TEXT")
    private String newSnapshot;

    /** When the change happened. */
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /**
     * Required by JPA.
     */
    protected NotificationCategoryAudit() {
        // Required by JPA.
    }

    /**
     * Creates an audit row.
     *
     * @param kind target kind.
     * @param key category code or notification type.
     * @param auditAction action.
     * @param auditAdminId admin subject id.
     * @param auditReason reason the admin gave.
     * @param snapshots JSON state before and after the change.
     * @param timestamp when the change happened.
     */
    public NotificationCategoryAudit(final String kind,
                                     final String key,
                                     final String auditAction,
                                     final String auditAdminId,
                                     final String auditReason,
                                     final Snapshots snapshots,
                                     final Instant timestamp) {
        this.targetKind = kind;
        this.targetKey = key;
        this.action = auditAction;
        this.adminId = auditAdminId;
        this.reason = auditReason;
        this.previousSnapshot = snapshots.previous();
        this.newSnapshot = snapshots.current();
        this.createdAt = timestamp;
    }

    /**
     * JSON state of the row before and after a change.
     *
     * @param previous state before, or {@code null} on create.
     * @param current state after, or {@code null} on delete.
     */
    public record Snapshots(String previous, String current) {
    }

    /**
     * Gets the audit row identifier.
     *
     * @return identifier.
     */
    public Long getId() {
        return id;
    }

    /**
     * Gets the target kind.
     *
     * @return target kind.
     */
    public String getTargetKind() {
        return targetKind;
    }

    /**
     * Gets the category code or notification type that changed.
     *
     * @return target key.
     */
    public String getTargetKey() {
        return targetKey;
    }

    /**
     * Gets the action.
     *
     * @return action.
     */
    public String getAction() {
        return action;
    }

    /**
     * Gets the admin subject id.
     *
     * @return admin id.
     */
    public String getAdminId() {
        return adminId;
    }

    /**
     * Gets the reason the admin gave.
     *
     * @return reason.
     */
    public String getReason() {
        return reason;
    }

    /**
     * Gets the JSON state before the change.
     *
     * @return previous snapshot, or {@code null} on create.
     */
    public String getPreviousSnapshot() {
        return previousSnapshot;
    }

    /**
     * Gets the JSON state after the change.
     *
     * @return new snapshot, or {@code null} on delete.
     */
    public String getNewSnapshot() {
        return newSnapshot;
    }

    /**
     * Gets when the change happened.
     *
     * @return creation timestamp.
     */
    public Instant getCreatedAt() {
        return createdAt;
    }
}
