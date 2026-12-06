package com.utn.socialnotifications.notifications.preference.dto;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.Map;

/**
 * Request to update notification preferences (HU-19).
 *
 * @param categories map of category names to their new in-app enabled state.
 * @param soundEnabled whether global notification sound is enabled.
 * @param chatSoundEnabled whether chat sound is enabled.
 * @param channelPreferences optional matrix of category x channel.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record UpdateNotificationPreferencesRequest(
        @JsonProperty("categories") Map<String, Boolean> categories,
        @JsonProperty("sound_enabled") @JsonAlias("soundEnabled") Boolean soundEnabled,
        @JsonProperty("chat_sound_enabled") @JsonAlias("chatSoundEnabled") Boolean chatSoundEnabled,
        @JsonProperty("channel_preferences") @JsonAlias("channelPreferences")
        Map<String, Map<String, Boolean>> channelPreferences) {

    /**
     * Backward-compatible constructor without the chat sound flag.
     *
     * @param categoryMap in-app category map.
     * @param sound whether global sound is enabled.
     * @param channels per-channel matrix.
     */
    public UpdateNotificationPreferencesRequest(final Map<String, Boolean> categoryMap, final Boolean sound,
                                                final Map<String, Map<String, Boolean>> channels) {
        this(categoryMap, sound, null, channels);
    }

    /**
     * Backward-compatible constructor without the channel matrix.
     *
     * @param categoryMap in-app category map.
     * @param sound whether global sound is enabled.
     */
    public UpdateNotificationPreferencesRequest(final Map<String, Boolean> categoryMap, final Boolean sound) {
        this(categoryMap, sound, null, null);
    }
}
