package com.utn.socialnotifications.chat.poll;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.UUID;

/**
 * Live event sent when a poll is created, voted or closed.
 *
 * @param eventType always {@code POLL_UPDATED}.
 * @param channelId channel.
 * @param poll channel-wide poll snapshot.
 */
public record PollUpdatedEvent(
        @JsonProperty("event_type") String eventType,
        @JsonProperty("channel_id") UUID channelId,
        @JsonProperty("poll") PollSnapshot poll) {

    /** Event discriminator. */
    public static final String TYPE = "POLL_UPDATED";

    /**
     * Creates the event.
     *
     * @param channelId channel.
     * @param poll poll snapshot.
     * @return event.
     */
    public static PollUpdatedEvent of(final UUID channelId, final PollSnapshot poll) {
        return new PollUpdatedEvent(TYPE, channelId, poll);
    }
}
