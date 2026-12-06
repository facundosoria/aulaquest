package com.utn.socialnotifications.notifications.externalgroup;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;

/**
 * What a caller may see. Secrets stay on the server.
 *
 * @param telegramJoinUrl invite for the Telegram group, or null.
 * @param discordJoinUrl invite for the Discord server, or null.
 * @param telegramReady true when the bot is bound to a group.
 * @param discordReady true when the faculty bot has a guild, a channel and a token.
 * @param status external group lifecycle status (ACTIVE, CLOSED).
 * @param telegramThreadId Telegram forum topic/thread identifier, or null.
 * @param discordThreadId Discord thread snowflake, or null.
 * @param discordThreadName Discord thread name, or null.
 * @param closedAt closure timestamp, or null.
 * @param discordGuildId Discord guild snowflake, or null.
 * @param discordChannelId Discord channel snowflake, or null.
 * @param discordBotReady true when the faculty bot can publish to the course channel.
 */
public record ExternalGroupView(
        String telegramJoinUrl,
        String discordJoinUrl,
        boolean telegramReady,
        boolean discordReady,
        @JsonProperty("status") @JsonAlias("status")
        String status,
        @JsonProperty("telegram_thread_id") @JsonAlias("telegramThreadId")
        Long telegramThreadId,
        @JsonProperty("discord_thread_id") @JsonAlias("discordThreadId")
        String discordThreadId,
        @JsonProperty("discord_thread_name") @JsonAlias("discordThreadName")
        String discordThreadName,
        @JsonProperty("closed_at") @JsonAlias("closedAt")
        Instant closedAt,
        @JsonProperty("discord_guild_id") @JsonAlias("discordGuildId")
        String discordGuildId,
        @JsonProperty("discord_channel_id") @JsonAlias("discordChannelId")
        String discordChannelId,
        @JsonProperty("discord_bot_ready") @JsonAlias("discordBotReady")
        boolean discordBotReady
) {

    /**
     * Backward-compatible constructor without status and thread fields.
     *
     * @param telegramJoin invite for Telegram.
     * @param discordJoin invite for Discord.
     * @param isTelegramReady Telegram ready flag.
     * @param isDiscordReady Discord ready flag.
     */
    public ExternalGroupView(final String telegramJoin,
                             final String discordJoin,
                             final boolean isTelegramReady,
                             final boolean isDiscordReady) {
        this(telegramJoin, discordJoin, isTelegramReady, isDiscordReady, "ACTIVE", null, null, null, null,
                null, null, isDiscordReady);
    }

    /**
     * View used when the course has no row yet.
     *
     * @return empty invites and both channels not ready.
     */
    public static ExternalGroupView empty() {
        return new ExternalGroupView(null, null, false, false, "ACTIVE", null, null, null, null,
                null, null, false);
    }

    /**
     * Hides the bot token and the Telegram chat id. A paused course also hides its invites.
     *
     * @param group stored row.
     * @return the public view. Discord is not ready until the bot token is also configured.
     */
    public static ExternalGroupView from(final CourseExternalGroup group) {
        return from(group, false);
    }

    /**
     * Hides the bot token and the Telegram chat id. A paused course also hides its invites.
     *
     * @param group stored row.
     * @param botConfigured true when {@code DISCORD_BOT_TOKEN} is present.
     * @return the public view.
     */
    public static ExternalGroupView from(final CourseExternalGroup group, final boolean botConfigured) {
        boolean closed = CourseExternalGroupService.STATUS_CLOSED.equalsIgnoreCase(group.getStatus());
        boolean botReady = group.isDiscordReady() && botConfigured;
        return new ExternalGroupView(
                closed ? null : group.getTelegramInviteUrl(),
                closed ? null : group.getDiscordInviteUrl(),
                group.isTelegramReady(),
                botReady,
                group.getStatus(),
                group.getTelegramThreadId(),
                group.getDiscordThreadId(),
                group.getDiscordThreadName(),
                group.getClosedAt(),
                group.getDiscordGuildId(),
                group.getDiscordChannelId(),
                botReady);
    }
}
