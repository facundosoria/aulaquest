package com.utn.socialnotifications.chat.read;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.util.UUID;

/**
 * Live event sent when one person marks a channel as read.
 *
 * @param eventType always {@code READ_STATE_UPDATED}.
 * @param channelId channel.
 * @param userId reader.
 * @param lastReadAt read instant.
 */
public record ReadStateUpdatedEvent(
        @JsonProperty("event_type") String eventType,
        @JsonProperty("channel_id") UUID channelId,
        @JsonProperty("user_id") UUID userId,
        @JsonProperty("last_read_at") Instant lastReadAt) {

    /** Event discriminator. */
    public static final String TYPE = "READ_STATE_UPDATED";

    /**
     * Creates the event.
     *
     * @param channelId channel.
     * @param userId reader.
     * @param lastReadAt read instant.
     * @return event.
     */
    public static ReadStateUpdatedEvent of(final UUID channelId, final UUID userId, final Instant lastReadAt) {
        return new ReadStateUpdatedEvent(TYPE, channelId, userId, lastReadAt);
    }
}
