package com.utn.socialnotifications.notifications.category.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.Objects;

/**
 * Admin-managed category that groups notification types for the bell filter.
 *
 * <p>The {@code code} is the stable key and also the transloco key the frontend translates
 * ({@code notifications.categories.CODE}). {@code defaultLabel} is the Spanish text shown when the
 * frontend has no translation, which happens for categories an admin creates at runtime.
 */
@SuppressWarnings("PMD.CommentSize")
@Entity
@Table(name = "notification_category")
public class NotificationCategory {

    /** Stable SCREAMING_SNAKE_CASE key. Never changes once created. */
    @Id
    @Column(name = "code", nullable = false, updatable = false, length = CategorySpecs.CODE_LENGTH)
    private String code;

    /** Fallback label shown when the frontend has no translation for the code. */
    @Column(name = "default_label", nullable = false, length = CategorySpecs.LABEL_LENGTH)
    private String defaultLabel;

    /** Position in the filter list, ascending. */
    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    /** Inactive categories are hidden from the filter and their types resolve to {@code OTHER}. */
    @Column(name = "active", nullable = false)
    private boolean active;

    /** System categories cannot be disabled or deleted. Only {@code OTHER} is seeded as one. */
    @Column(name = "system_defined", nullable = false, updatable = false)
    private boolean systemDefined;

    /** Gateway subject id of the admin that last changed the row. */
    @Column(name = "updated_by", nullable = false, length = CategorySpecs.ADMIN_ID_LENGTH)
    private String updatedBy;

    /** Creation timestamp. */
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /** Last update timestamp. */
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /** Optimistic-locking version. */
    @Version
    @Column(name = "version", nullable = false)
    private long version;

    /**
     * Required by JPA.
     */
    protected NotificationCategory() {
        // Required by JPA.
    }

    /**
     * Creates an active, non-system category.
     *
     * @param categoryCode stable SCREAMING_SNAKE_CASE key.
     * @param label fallback label.
     * @param order position in the filter list.
     * @param adminId admin subject id.
     * @param timestamp creation timestamp.
     */
    public NotificationCategory(final String categoryCode,
                                final String label,
                                final int order,
                                final String adminId,
                                final Instant timestamp) {
        this.code = Objects.requireNonNull(categoryCode, "code is required");
        this.defaultLabel = Objects.requireNonNull(label, "defaultLabel is required");
        this.sortOrder = order;
        this.active = true;
        this.updatedBy = Objects.requireNonNull(adminId, "updatedBy is required");
        this.createdAt = Objects.requireNonNull(timestamp, "createdAt is required");
        this.updatedAt = timestamp;
    }

    /**
     * Applies an admin edit. {@code null} arguments keep the current value.
     *
     * @param label new fallback label, or {@code null}.
     * @param order new position, or {@code null}.
     * @param enabled new active flag, or {@code null}.
     * @param adminId admin subject id.
     * @param timestamp update timestamp.
     * @return {@code true} when at least one value changed.
     */
    public boolean edit(final String label, final Integer order, final Boolean enabled,
                        final String adminId, final Instant timestamp) {
        boolean changed = false;
        if (label != null && !label.equals(defaultLabel)) {
            defaultLabel = label;
            changed = true;
        }
        if (order != null && order != sortOrder) {
            sortOrder = order;
            changed = true;
        }
        if (enabled != null && enabled != active) {
            active = enabled;
            changed = true;
        }
        if (changed) {
            updatedBy = adminId;
            updatedAt = timestamp;
        }
        return changed;
    }

    /**
     * Gets the stable key.
     *
     * @return category code.
     */
    public String getCode() {
        return code;
    }

    /**
     * Gets the fallback label.
     *
     * @return default label.
     */
    public String getDefaultLabel() {
        return defaultLabel;
    }

    /**
     * Gets the position in the filter list.
     *
     * @return sort order.
     */
    public int getSortOrder() {
        return sortOrder;
    }

    /**
     * Tells whether the category is shown in the filter.
     *
     * @return active flag.
     */
    public boolean isActive() {
        return active;
    }

    /**
     * Tells whether the category is protected from being disabled or deleted.
     *
     * @return system flag.
     */
    public boolean isSystemDefined() {
        return systemDefined;
    }

    /**
     * Gets the admin that last changed the row.
     *
     * @return admin subject id.
     */
    public String getUpdatedBy() {
        return updatedBy;
    }

    /**
     * Gets the creation timestamp.
     *
     * @return creation timestamp.
     */
    public Instant getCreatedAt() {
        return createdAt;
    }

    /**
     * Gets the last update timestamp.
     *
     * @return update timestamp.
     */
    public Instant getUpdatedAt() {
        return updatedAt;
    }

    /**
     * Gets the optimistic-locking version.
     *
     * @return version.
     */
    public long getVersion() {
        return version;
    }
}
