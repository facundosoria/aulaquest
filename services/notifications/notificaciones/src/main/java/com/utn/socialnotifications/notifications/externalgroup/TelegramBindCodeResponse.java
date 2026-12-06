package com.utn.socialnotifications.notifications.externalgroup;

import java.time.Instant;

/**
 * Link the professor opens to add the bot to a group.
 *
 * @param deepLink startgroup URL. The code is not the course id.
 * @param expiresAt moment the code stops being accepted.
 */
public record TelegramBindCodeResponse(String deepLink, Instant expiresAt) {
}
