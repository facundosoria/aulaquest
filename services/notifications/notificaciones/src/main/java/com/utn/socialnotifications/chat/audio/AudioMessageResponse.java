package com.utn.socialnotifications.chat.audio;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.UUID;

/**
 * Result of sending an audio message.
 *
 * @param messageId stored message.
 * @param channelId channel.
 * @param audio attachment metadata.
 */
public record AudioMessageResponse(
        @JsonProperty("message_id") UUID messageId,
        @JsonProperty("channel_id") UUID channelId,
        @JsonProperty("audio") AudioAttachmentResponse audio) {
}
