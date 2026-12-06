package com.utn.socialnotifications.notifications.useraccount;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.Set;

/**
 * Request to update a user's notification category preferences.
 *
 * @param telegramCategories category preferences for Telegram delivery.
 * @param discordCategories category preferences for Discord delivery.
 */
public record UpdateUserExternalPreferencesRequest(
        @JsonProperty("telegram_categories") @JsonAlias("telegramCategories")
        Set<@NotBlank @Size(max = MAX_CATEGORY_LENGTH) String> telegramCategories,
        @JsonProperty("discord_categories") @JsonAlias("discordCategories")
        Set<@NotBlank @Size(max = MAX_CATEGORY_LENGTH) String> discordCategories
) {

    /** Maximum allowed characters for category identifier strings. */
    public static final int MAX_CATEGORY_LENGTH = 50;
}
