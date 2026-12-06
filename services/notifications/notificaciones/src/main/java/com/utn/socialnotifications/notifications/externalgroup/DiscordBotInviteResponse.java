package com.utn.socialnotifications.notifications.externalgroup;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;

/**
 * Link the professor opens to add the faculty bot to a Discord server.
 *
 * @param inviteUrl Discord OAuth authorize URL. The state is not the course id.
 * @param expiresAt moment the state stops being accepted.
 */
public record DiscordBotInviteResponse(
        @JsonProperty("invite_url") @JsonAlias("inviteUrl")
        String inviteUrl,
        @JsonProperty("expires_at") @JsonAlias("expiresAt")
        Instant expiresAt
) {
}
