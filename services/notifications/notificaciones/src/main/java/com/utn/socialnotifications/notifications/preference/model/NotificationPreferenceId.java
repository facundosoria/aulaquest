package com.utn.socialnotifications.notifications.preference.model;

import java.io.Serializable;
import java.util.Objects;
import java.util.UUID;

/**
 * Composite key for notification preferences: one row per user and category.
 */
public final class NotificationPreferenceId implements Serializable {

    /** Serialization version. */
    private static final long serialVersionUID = 1L;

    /** User identifier. */
    private UUID userId;

    /** Category code. */
    private String category;

    /**
     * Required by JPA.
     */
    public NotificationPreferenceId() {
        // Required by JPA.
    }

    /**
     * Creates the composite key.
     *
     * @param prefUserId user identifier.
     * @param prefCategory category code.
     */
    public NotificationPreferenceId(final UUID prefUserId, final String prefCategory) {
        this.userId = prefUserId;
        this.category = prefCategory;
    }

    /**
     * Gets the user identifier.
     *
     * @return user identifier.
     */
    public UUID getUserId() {
        return userId;
    }

    /**
     * Sets the user identifier.
     *
     * @param newUserId user identifier.
     */
    public void setUserId(final UUID newUserId) {
        this.userId = newUserId;
    }

    /**
     * Gets the category code.
     *
     * @return category code.
     */
    public String getCategory() {
        return category;
    }

    /**
     * Sets the category code.
     *
     * @param newCategory category code.
     */
    public void setCategory(final String newCategory) {
        this.category = newCategory;
    }

    @Override
    public boolean equals(final Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof NotificationPreferenceId that)) {
            return false;
        }
        return Objects.equals(userId, that.userId) && Objects.equals(category, that.category);
    }

    @Override
    public int hashCode() {
        return Objects.hash(userId, category);
    }
}
