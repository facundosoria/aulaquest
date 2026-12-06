package com.utn.socialnotifications.notifications.preference.dto;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.Map;

/**
 * User preferences for notification categories, per-channel cells and sound (HU-19).
 *
 * @param categories map of each PAL category to whether the in-app bell is enabled.
 * @param soundEnabled whether sound playback is enabled for notifications.
 * @param chatSoundEnabled whether chat sound is enabled, independently of the global sound.
 * @param channelPreferences matrix of category x channel.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
@SuppressWarnings("PMD.CommentSize")
public record NotificationPreferencesResponse(
        @JsonProperty("categories") Map<String, Boolean> categories,
        @JsonProperty("sound_enabled") @JsonAlias("soundEnabled") boolean soundEnabled,
        @JsonProperty("chat_sound_enabled") @JsonAlias("chatSoundEnabled") boolean chatSoundEnabled,
        @JsonProperty("channel_preferences") @JsonAlias("channelPreferences")
        Map<String, Map<String, Boolean>> channelPreferences) {

    /**
     * Backward-compatible constructor without the chat sound flag.
     *
     * @param categoryMap in-app category map.
     * @param sound whether global sound is enabled.
     * @param channels per-channel matrix.
     */
    public NotificationPreferencesResponse(final Map<String, Boolean> categoryMap, final boolean sound,
                                           final Map<String, Map<String, Boolean>> channels) {
        this(categoryMap, sound, true, channels);
    }

    /**
     * Backward-compatible constructor without the channel matrix.
     *
     * @param categoryMap in-app category map.
     * @param sound whether global sound is enabled.
     */
    public NotificationPreferencesResponse(final Map<String, Boolean> categoryMap, final boolean sound) {
        this(categoryMap, sound, true, Map.of());
    }
}
