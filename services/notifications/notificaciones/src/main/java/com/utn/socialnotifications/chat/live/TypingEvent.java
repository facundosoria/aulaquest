package com.utn.socialnotifications.chat.live;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.util.UUID;

/**
 * Ephemeral "is typing" event. It is never persisted.
 *
 * @param eventType always {@code TYPING}.
 * @param channelId channel.
 * @param userId person typing.
 * @param typing true while typing, false when they stopped.
 * @param expiresAt moment the client should clear the indicator.
 */
@SuppressWarnings("PMD.CommentSize")
public record TypingEvent(
        @JsonProperty("event_type") String eventType,
        @JsonProperty("channel_id") UUID channelId,
        @JsonProperty("user_id") UUID userId,
        @JsonProperty("typing") boolean typing,
        @JsonProperty("expires_at") Instant expiresAt) {

    /** Event discriminator. */
    public static final String TYPE = "TYPING";

    /**
     * Creates the event.
     *
     * @param channelId channel.
     * @param userId person.
     * @param typing typing flag.
     * @param expiresAt expiry.
     * @return event.
     */
    public static TypingEvent of(final UUID channelId, final UUID userId, final boolean typing,
                                 final Instant expiresAt) {
        return new TypingEvent(TYPE, channelId, userId, typing, expiresAt);
    }
}
