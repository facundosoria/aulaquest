package com.utn.socialnotifications.notifications.externalgroup;

import java.util.Locale;
import java.util.Optional;

/**
 * External group a course invites its students to. Each one is invited and decided on its own.
 */
@SuppressWarnings("PMD.CommentSize")
public enum ExternalGroupChannel {

    /** The course Telegram group. */
    TELEGRAM,

    /** The course Discord server. */
    DISCORD;

    /**
     * Reads the channel from a path segment such as {@code telegram} or {@code discord}.
     *
     * @param raw path segment, in any case.
     * @return the channel, or empty when the segment names none.
     */
    public static Optional<ExternalGroupChannel> fromPath(final String raw) {
        if (raw == null) {
            return Optional.empty();
        }
        return switch (raw.trim().toUpperCase(Locale.ROOT)) {
            case "TELEGRAM" -> Optional.of(TELEGRAM);
            case "DISCORD" -> Optional.of(DISCORD);
            default -> Optional.empty();
        };
    }

    /**
     * Invite students of this channel are asked to join, as the course shows it right now.
     *
     * @param view public view of the course groups; a paused group has no invites.
     * @return the invite, or {@code null} when there is none to offer.
     */
    public String inviteOf(final ExternalGroupView view) {
        final String invite = this == TELEGRAM ? view.telegramJoinUrl() : view.discordJoinUrl();
        return invite == null || invite.isBlank() ? null : invite;
    }
}
