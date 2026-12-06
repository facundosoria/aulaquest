package com.utn.socialnotifications.notifications.useraccount;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;

/**
 * Link the user opens to authorize personal Discord with {@code identify}.
 *
 * @param authorizeUrl Discord OAuth authorize URL. The state is not the user id.
 * @param expiresAt moment the state stops being accepted.
 */
public record DiscordUserOAuthResponse(
        @JsonProperty("authorize_url") @JsonAlias("authorizeUrl")
        String authorizeUrl,
        @JsonProperty("expires_at") @JsonAlias("expiresAt")
        Instant expiresAt
) {
}
