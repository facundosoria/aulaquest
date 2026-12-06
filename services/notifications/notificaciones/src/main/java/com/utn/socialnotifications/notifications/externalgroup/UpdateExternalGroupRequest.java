package com.utn.socialnotifications.notifications.externalgroup;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Professor edit. A null field is left unchanged. A blank field clears it.
 *
 * @param telegramInviteUrl Telegram invite, or blank to clear.
 * @param discordInviteUrl Discord invite, or blank to clear.
 * @param telegramThreadId Telegram forum topic/thread identifier, or null/0 to clear.
 * @param discordThreadId Discord thread snowflake, or blank to clear.
 * @param discordThreadName Discord forum thread name, or blank to clear.
 * @param discordGuildId Discord guild snowflake, or blank to clear.
 * @param discordChannelId Discord channel snowflake, or blank to clear.
 */
public record UpdateExternalGroupRequest(
        @JsonProperty("telegram_invite_url") @JsonAlias("telegramInviteUrl")
        String telegramInviteUrl,
        @JsonProperty("discord_invite_url") @JsonAlias("discordInviteUrl")
        String discordInviteUrl,
        @JsonProperty("telegram_thread_id") @JsonAlias("telegramThreadId")
        Long telegramThreadId,
        @JsonProperty("discord_thread_id") @JsonAlias("discordThreadId")
        String discordThreadId,
        @JsonProperty("discord_thread_name") @JsonAlias("discordThreadName")
        String discordThreadName,
        @JsonProperty("discord_guild_id") @JsonAlias("discordGuildId")
        String discordGuildId,
        @JsonProperty("discord_channel_id") @JsonAlias("discordChannelId")
        String discordChannelId
) {

    /**
     * Invite-only edit.
     *
     * @param telegramInvite Telegram invite.
     * @param discordInvite Discord invite.
     */
    public UpdateExternalGroupRequest(final String telegramInvite, final String discordInvite) {
        this(telegramInvite, discordInvite, null, null, null, null, null);
    }

    /**
     * Invite and thread edit without Discord bot fields.
     *
     * @param telegramInvite Telegram invite.
     * @param discordInvite Discord invite.
     * @param telegramThread Telegram thread id.
     * @param discordThread Discord thread id.
     * @param discordThreadTitle Discord thread name.
     */
    public UpdateExternalGroupRequest(final String telegramInvite,
                                      final String discordInvite,
                                      final Long telegramThread,
                                      final String discordThread,
                                      final String discordThreadTitle) {
        this(telegramInvite, discordInvite, telegramThread, discordThread, discordThreadTitle, null, null);
    }
}
