package com.utn.socialnotifications.notifications.preference.model;

import java.io.Serializable;
import java.util.Objects;
import java.util.UUID;

/**
 * Composite key of a per-channel preference row.
 */
public final class NotificationChannelPreferenceId implements Serializable {

    private static final long serialVersionUID = 1L;

    /** User identifier. */
    private UUID userId;

    /** Category code. */
    private String category;

    /** Channel name. */
    private String channel;

    /** JPA. */
    public NotificationChannelPreferenceId() {
    }

    /**
     * Creates the key.
     *
     * @param prefUserId user identifier.
     * @param prefCategory category code.
     * @param prefChannel channel name.
     */
    public NotificationChannelPreferenceId(final UUID prefUserId, final String prefCategory, final String prefChannel) {
        this.userId = prefUserId;
        this.category = prefCategory;
        this.channel = prefChannel;
    }

    @Override
    public boolean equals(final Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof NotificationChannelPreferenceId that)) {
            return false;
        }
        return Objects.equals(userId, that.userId)
                && Objects.equals(category, that.category)
                && Objects.equals(channel, that.channel);
    }

    @Override
    public int hashCode() {
        return Objects.hash(userId, category, channel);
    }
}
