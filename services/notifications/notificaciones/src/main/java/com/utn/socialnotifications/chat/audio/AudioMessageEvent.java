package com.utn.socialnotifications.chat.audio;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.UUID;

/**
 * Live event sent after an audio message is stored.
 *
 * @param eventType always {@code AUDIO_MESSAGE}.
 * @param channelId channel.
 * @param messageId message.
 * @param audio attachment metadata.
 */
public record AudioMessageEvent(
        @JsonProperty("event_type") String eventType,
        @JsonProperty("channel_id") UUID channelId,
        @JsonProperty("message_id") UUID messageId,
        @JsonProperty("audio") AudioAttachmentResponse audio) {

    /** Event discriminator. */
    public static final String TYPE = "AUDIO_MESSAGE";

    /**
     * Creates the event.
     *
     * @param channelId channel.
     * @param messageId message.
     * @param audio attachment.
     * @return event.
     */
    public static AudioMessageEvent of(final UUID channelId, final UUID messageId,
                                       final AudioAttachmentResponse audio) {
        return new AudioMessageEvent(TYPE, channelId, messageId, audio);
    }
}
