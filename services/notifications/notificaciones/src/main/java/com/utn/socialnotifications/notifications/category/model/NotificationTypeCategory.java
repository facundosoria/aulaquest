package com.utn.socialnotifications.notifications.category.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.Objects;

/**
 * Assigns one notification type to one category. A type without a row resolves to
 * {@link CategorySpecs#OTHER}.
 */
@SuppressWarnings("PMD.CommentSize")
@Entity
@Table(name = "notification_type_category")
public class NotificationTypeCategory {

    /** Notification type, as stored in {@code user_notifications.notification_type}. */
    @Id
    @Column(name = "notification_type", nullable = false, updatable = false, length = CategorySpecs.TYPE_LENGTH)
    private String notificationType;

    /** Code of the category the type belongs to. */
    @Column(name = "category_code", nullable = false, length = CategorySpecs.CODE_LENGTH)
    private String categoryCode;

    /** Gateway subject id of the admin that last changed the row. */
    @Column(name = "updated_by", nullable = false, length = CategorySpecs.ADMIN_ID_LENGTH)
    private String updatedBy;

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
    protected NotificationTypeCategory() {
        // Required by JPA.
    }

    /**
     * Creates a mapping.
     *
     * @param type notification type.
     * @param category category code.
     * @param adminId admin subject id.
     * @param timestamp creation timestamp.
     */
    public NotificationTypeCategory(final String type, final String category, final String adminId,
                                    final Instant timestamp) {
        this.notificationType = Objects.requireNonNull(type, "notificationType is required");
        this.categoryCode = Objects.requireNonNull(category, "categoryCode is required");
        this.updatedBy = Objects.requireNonNull(adminId, "updatedBy is required");
        this.updatedAt = Objects.requireNonNull(timestamp, "updatedAt is required");
    }

    /**
     * Moves the type to another category.
     *
     * @param category new category code.
     * @param adminId admin subject id.
     * @param timestamp update timestamp.
     * @return {@code true} when the category changed.
     */
    public boolean moveTo(final String category, final String adminId, final Instant timestamp) {
        if (categoryCode.equals(category)) {
            return false;
        }
        categoryCode = category;
        updatedBy = adminId;
        updatedAt = timestamp;
        return true;
    }

    /**
     * Gets the notification type.
     *
     * @return notification type.
     */
    public String getNotificationType() {
        return notificationType;
    }

    /**
     * Gets the category code.
     *
     * @return category code.
     */
    public String getCategoryCode() {
        return categoryCode;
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
