package com.utn.socialnotifications.notifications.preference.model;

import java.util.Locale;
import java.util.Set;

/**
 * Delivery channels a user can enable or disable per category.
 */
public enum NotificationChannel {

    /** In-app bell. */
    IN_APP,

    /** Email. */
    EMAIL,

    /** Personal Telegram. */
    TELEGRAM,

    /** Personal Discord. */
    DISCORD;

    /** All channels, in UI order. */
    public static final Set<NotificationChannel> ALL = Set.of(IN_APP, EMAIL, TELEGRAM, DISCORD);

    /**
     * Parses a channel name, accepting the enum name.
     *
     * @param raw channel name.
     * @return the channel, or {@code null} when unknown.
     */
    public static NotificationChannel from(final String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return NotificationChannel.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }
}
