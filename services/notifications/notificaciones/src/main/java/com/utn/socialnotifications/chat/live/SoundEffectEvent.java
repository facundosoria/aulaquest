package com.utn.socialnotifications.chat.live;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.UUID;

/**
 * Ephemeral soundboard effect sent by a chat participant. It is never persisted.
 *
 * @param eventType always {@code SOUND_EFFECT}.
 * @param channelId channel.
 * @param userId person who sent the effect.
 * @param soundId identifier of the sound from the client catalog.
 */
@SuppressWarnings("PMD.CommentSize")
public record SoundEffectEvent(
        @JsonProperty("event_type") String eventType,
        @JsonProperty("channel_id") UUID channelId,
        @JsonProperty("user_id") UUID userId,
        @JsonProperty("sound_id") String soundId) {

    /** Event discriminator. */
    public static final String TYPE = "SOUND_EFFECT";

    /**
     * Creates the event.
     *
     * @param channelId channel.
     * @param userId sender.
     * @param soundId sound identifier.
     * @return event.
     */
    public static SoundEffectEvent of(final UUID channelId, final UUID userId, final String soundId) {
        return new SoundEffectEvent(TYPE, channelId, userId, soundId);
    }
}
