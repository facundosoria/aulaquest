package com.utn.socialnotifications.notifications.stream;

import java.util.UUID;

/**
 * In-process signal published after a bell mutation commits.
 *
 * @param organizationId organization whose streams should receive {@code event}.
 * @param userId owner whose open streams should receive {@code event}.
 * @param event payload forwarded to those streams.
 * @param shownInBell {@code false} for a chat message or mention: it only feeds the personal
 *     Telegram copy and never reaches the open streams.
 */
@SuppressWarnings("PMD.CommentSize")
public record UserNotificationStreamSignal(UUID organizationId, UUID userId, NotificationStreamEvent event,
                                           boolean shownInBell) {

    /**
     * Signal of a change the bell shows.
     *
     * @param organization organization whose streams should receive {@code change}.
     * @param owner owner whose open streams should receive {@code change}.
     * @param change payload forwarded to those streams.
     */
    public UserNotificationStreamSignal(final UUID organization, final UUID owner,
                                        final NotificationStreamEvent change) {
        this(organization, owner, change, true);
    }
}
