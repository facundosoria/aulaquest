package com.utn.socialnotifications.notifications.useraccount;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Public view of a user's 1:1 external channels and notification category preferences.
 *
 * @param userId owner user identifier.
 * @param telegramLinked true when Telegram is bound.
 * @param telegramChatIdMasked masked Telegram chat identifier, or null.
 * @param discordLinked true when Discord OAuth identify is bound.
 * @param discordDmReachable true when Discord allows 1:1 DMs (shares a mutual server with the bot).
 * @param availableCategories complete catalog of available notification categories.
 * @param telegramCategories categories enabled for Telegram delivery.
 * @param discordCategories categories enabled for Discord delivery.
 * @param linkedAt moment the first external channel was linked, or null.
 * @param updatedAt moment preferences were last modified, or null.
 */
public record UserExternalAccountView(
        @JsonProperty("user_id") @JsonAlias("userId")
        UUID userId,
        @JsonProperty("telegram_linked") @JsonAlias("telegramLinked")
        boolean telegramLinked,
        @JsonProperty("telegram_chat_id_masked") @JsonAlias("telegramChatIdMasked")
        String telegramChatIdMasked,
        @JsonProperty("discord_linked") @JsonAlias("discordLinked")
        boolean discordLinked,
        @JsonProperty("discord_dm_reachable") @JsonAlias("discordDmReachable")
        boolean discordDmReachable,
        @JsonProperty("available_categories") @JsonAlias("availableCategories")
        List<String> availableCategories,
        @JsonProperty("telegram_categories") @JsonAlias("telegramCategories")
        Set<String> telegramCategories,
        @JsonProperty("discord_categories") @JsonAlias("discordCategories")
        Set<String> discordCategories,
        @JsonProperty("linked_at") @JsonAlias("linkedAt")
        Instant linkedAt,
        @JsonProperty("updated_at") @JsonAlias("updatedAt")
        Instant updatedAt
) {

    /**
     * Compatibility constructor without discordDmReachable.
     *
     * @param userId user identifier.
     * @param telegramLinked true when Telegram is bound.
     * @param telegramChatIdMasked masked Telegram chat identifier, or null.
     * @param discordLinked true when Discord OAuth identify is bound.
     * @param availableCategories complete catalog of available notification categories.
     * @param telegramCategories categories enabled for Telegram delivery.
     * @param discordCategories categories enabled for Discord delivery.
     * @param linkedAt timestamp of initial binding, or null.
     * @param updatedAt timestamp of latest modification, or null.
     */
    @SuppressWarnings({"checkstyle:ParameterNumber", "checkstyle:HiddenField"})
    public UserExternalAccountView(
            final UUID userId,
            final boolean telegramLinked,
            final String telegramChatIdMasked,
            final boolean discordLinked,
            final List<String> availableCategories,
            final Set<String> telegramCategories,
            final Set<String> discordCategories,
            final Instant linkedAt,
            final Instant updatedAt) {
        this(userId, telegramLinked, telegramChatIdMasked, discordLinked, true,
                availableCategories, telegramCategories, discordCategories, linkedAt, updatedAt);
    }

    /**
     * Builds the view from a persisted account, masking sensitive tokens.
     *
     * @param account persisted user account entity, or null.
     * @param targetUserId user identifier.
     * @return view representation.
     */
    public static UserExternalAccountView from(final UserExternalAccount account, final UUID targetUserId) {
        List<String> catalog = Arrays.stream(NotificationCategory.values()).map(Enum::name).toList();
        if (account == null) {
            return new UserExternalAccountView(
                    targetUserId,
                    false,
                    null,
                    false,
                    true,
                    catalog,
                    Collections.emptySet(),
                    Collections.emptySet(),
                    null,
                    null);
        }
        boolean reachable = account.getDiscordDmRefusedAt() == null;
        return new UserExternalAccountView(
                targetUserId,
                account.isTelegramLinked(),
                maskChatId(account.getTelegramChatId()),
                account.isDiscordLinked(),
                reachable,
                catalog,
                account.getTelegramCategoriesSet(),
                account.getDiscordCategoriesSet(),
                account.getLinkedAt(),
                account.getUpdatedAt());
    }

    /** Number of unmasked trailing characters shown in masked chat IDs. */
    private static final int MASK_VISIBLE_CHARS = 4;

    private static String maskChatId(final String chatId) {
        if (chatId == null || chatId.isBlank()) {
            return null;
        }
        if (chatId.length() <= MASK_VISIBLE_CHARS) {
            return "***" + chatId;
        }
        return "*".repeat(chatId.length() - MASK_VISIBLE_CHARS)
                + chatId.substring(chatId.length() - MASK_VISIBLE_CHARS);
    }
}
