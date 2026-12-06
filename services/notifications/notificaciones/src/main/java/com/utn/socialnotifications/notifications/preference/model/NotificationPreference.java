package com.utn.socialnotifications.notifications.preference.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * A user's notification preference for one category and sound settings (HU-19).
 */
@Entity
@Table(name = "notification_preferences")
@IdClass(NotificationPreferenceId.class)
@SuppressWarnings("PMD.CommentSize")
public class NotificationPreference {

    /** User identifier. */
    @Id
    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    /** Category code. */
    @Id
    @Column(name = "category", nullable = false, updatable = false)
    private String category;

    /** Whether notifications for this category are enabled. */
    @Column(name = "enabled", nullable = false)
    private boolean enabled;

    /** Whether sound is enabled for notifications. */
    @Column(name = "sound_enabled", nullable = false)
    private boolean soundEnabled;

    /** Whether chat sound is enabled, independently of the global notification sound. */
    @Column(name = "chat_sound_enabled", nullable = false)
    private boolean chatSoundEnabled;

    /** Timestamp when this preference was last updated. */
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /**
     * Required by JPA.
     */
    protected NotificationPreference() {
        // Required by JPA.
    }

    /**
     * Creates a new notification preference.
     *
     * @param prefUserId user identifier.
     * @param prefCategory category code.
     * @param isEnabled whether this category is enabled.
     * @param isSoundEnabled whether sound is enabled.
     * @param timestamp last updated instant.
     */
    public NotificationPreference(final UUID prefUserId,
                                  final String prefCategory,
                                  final boolean isEnabled,
                                  final boolean isSoundEnabled,
                                  final Instant timestamp) {
        this(prefUserId, prefCategory, isEnabled, isSoundEnabled, true, timestamp);
    }

    /**
     * Creates a new notification preference with the independent chat sound flag.
     *
     * @param prefUserId user identifier.
     * @param prefCategory category code.
     * @param isEnabled whether this category is enabled.
     * @param isSoundEnabled whether global sound is enabled.
     * @param isChatSoundEnabled whether chat sound is enabled.
     * @param timestamp last updated instant.
     */
    public NotificationPreference(final UUID prefUserId,
                                  final String prefCategory,
                                  final boolean isEnabled,
                                  final boolean isSoundEnabled,
                                  final boolean isChatSoundEnabled,
                                  final Instant timestamp) {
        this.userId = prefUserId;
        this.category = prefCategory;
        this.enabled = isEnabled;
        this.soundEnabled = isSoundEnabled;
        this.chatSoundEnabled = isChatSoundEnabled;
        this.updatedAt = timestamp;
    }

    /**
     * Updates the preference values, keeping the stored chat sound flag.
     *
     * @param newEnabled new enabled status.
     * @param newSoundEnabled new sound status.
     * @param timestamp update instant.
     */
    public void update(final boolean newEnabled, final boolean newSoundEnabled, final Instant timestamp) {
        update(newEnabled, newSoundEnabled, this.chatSoundEnabled, timestamp);
    }

    /**
     * Updates the preference values.
     *
     * @param newEnabled new enabled status.
     * @param newSoundEnabled new global sound status.
     * @param newChatSoundEnabled new chat sound status.
     * @param timestamp update instant.
     */
    public void update(final boolean newEnabled, final boolean newSoundEnabled,
                       final boolean newChatSoundEnabled, final Instant timestamp) {
        this.enabled = newEnabled;
        this.soundEnabled = newSoundEnabled;
        this.chatSoundEnabled = newChatSoundEnabled;
        this.updatedAt = timestamp;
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
     * Gets the category code.
     *
     * @return category code.
     */
    public String getCategory() {
        return category;
    }

    /**
     * Returns whether the category is enabled.
     *
     * @return true if enabled.
     */
    public boolean isEnabled() {
        return enabled;
    }

    /**
     * Returns whether sound is enabled.
     *
     * @return true if sound is enabled.
     */
    public boolean isSoundEnabled() {
        return soundEnabled;
    }

    /**
     * Returns whether chat sound is enabled.
     *
     * @return true if chat sound is enabled.
     */
    public boolean isChatSoundEnabled() {
        return chatSoundEnabled;
    }

    /**
     * Gets the last updated timestamp.
     *
     * @return last updated timestamp.
     */
    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
