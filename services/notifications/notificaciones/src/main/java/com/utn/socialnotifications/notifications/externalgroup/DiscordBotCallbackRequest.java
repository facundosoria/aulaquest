package com.utn.socialnotifications.notifications.externalgroup;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Discord OAuth return values the professor sends after inviting the bot.
 *
 * @param state one-time value issued with the invite URL.
 * @param code authorization code returned by Discord OAuth2.
 * @param guildId guild Discord attached to the install, or blank when Discord omitted it.
 */
public record DiscordBotCallbackRequest(
        String state,
        String code,
        @JsonProperty("guild_id") @JsonAlias("guildId")
        String guildId
) {
    /**
     * Backward-compatible constructor without authorization code.
     *
     * @param state one-time value issued with the invite URL.
     * @param guildId guild Discord attached to the install, or blank when Discord omitted it.
     */
    @SuppressWarnings("checkstyle:HiddenField")
    public DiscordBotCallbackRequest(final String state, final String guildId) {
        this(state, null, guildId);
    }
}
