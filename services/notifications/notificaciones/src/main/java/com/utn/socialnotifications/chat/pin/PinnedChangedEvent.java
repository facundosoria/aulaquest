package com.utn.socialnotifications.chat.pin;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;
import java.util.UUID;

/**
 * Live event sent when the pins of a channel change.
 *
 * @param eventType always {@code PINNED_CHANGED}.
 * @param channelId channel.
 * @param pinnedMessages current pins, newest first.
 */
public record PinnedChangedEvent(
        @JsonProperty("event_type") String eventType,
        @JsonProperty("channel_id") UUID channelId,
        @JsonProperty("pinned_messages") List<PinnedMessageResponse> pinnedMessages) {

    /** Event discriminator. */
    public static final String TYPE = "PINNED_CHANGED";

    /**
     * Creates the event.
     *
     * @param channelId channel.
     * @param messages current pins.
     * @return event.
     */
    public static PinnedChangedEvent of(final UUID channelId, final List<PinnedMessageResponse> messages) {
        return new PinnedChangedEvent(TYPE, channelId, List.copyOf(messages));
    }
}
