package com.utn.socialnotifications.chat.live;

import java.util.UUID;

/**
 * One person's presence as the caller is allowed to see it.
 *
 * @param userId person asked about.
 * @param status what can be said about them.
 */
public record UserPresenceView(UUID userId, UserPresenceStatus status) {
}
