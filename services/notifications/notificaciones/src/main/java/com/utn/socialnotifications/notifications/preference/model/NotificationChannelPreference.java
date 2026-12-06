package com.utn.socialnotifications.notifications.preference.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * Whether one category should be delivered on one channel.
 */
@Entity
@Table(name = "notification_channel_preferences")
@IdClass(NotificationChannelPreferenceId.class)
@SuppressWarnings("PMD.CommentSize")
public class NotificationChannelPreference {

    /** Category column length, matches notification_channel_preferences.category. */
    private static final int CATEGORY_LENGTH = 50;

    /** Channel column length, matches notification_channel_preferences.channel. */
    private static final int CHANNEL_LENGTH = 20;

    /** User identifier. */
    @Id
    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    /** Canonical PAL category. */
    @Id
    @Column(name = "category", nullable = false, updatable = false, length = CATEGORY_LENGTH)
    private String category;

    /** Channel name. */
    @Id
    @Column(name = "channel", nullable = false, updatable = false, length = CHANNEL_LENGTH)
    private String channel;

    /** Whether this cell is enabled. */
    @Column(name = "enabled", nullable = false)
    private boolean enabled;

    /** Last update. */
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /** JPA. */
    protected NotificationChannelPreference() {
    }

    /**
     * Creates a preference cell.
     *
     * @param prefUserId user identifier.
     * @param prefCategory category code.
     * @param prefChannel channel name.
     * @param isEnabled whether it is enabled.
     * @param timestamp last update.
     */
    public NotificationChannelPreference(final UUID prefUserId, final String prefCategory, final String prefChannel,
                                         final boolean isEnabled, final Instant timestamp) {
        this.userId = prefUserId;
        this.category = prefCategory;
        this.channel = prefChannel;
        this.enabled = isEnabled;
        this.updatedAt = timestamp;
    }

    /**
     * Updates the cell.
     *
     * @param newEnabled new enabled status.
     * @param timestamp update instant.
     */
    public void update(final boolean newEnabled, final Instant timestamp) {
        this.enabled = newEnabled;
        this.updatedAt = timestamp;
    }

    /** @return user identifier. */
    public UUID getUserId() {
        return userId;
    }

    /** @return category code. */
    public String getCategory() {
        return category;
    }

    /** @return channel name. */
    public String getChannel() {
        return channel;
    }

    /** @return whether it is enabled. */
    public boolean isEnabled() {
        return enabled;
    }
}
