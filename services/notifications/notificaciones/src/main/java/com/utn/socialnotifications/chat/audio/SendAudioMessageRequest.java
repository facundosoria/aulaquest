package com.utn.socialnotifications.chat.audio;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.UUID;

/**
 * Body of sending an uploaded audio file as a message.
 *
 * @param attachmentId uploaded attachment.
 * @param clientMessageId optional idempotency key.
 * @param durationMs duration, or null.
 */
public record SendAudioMessageRequest(
        @JsonProperty("attachment_id") UUID attachmentId,
        @JsonProperty("client_message_id") String clientMessageId,
        @JsonProperty("duration_ms") Integer durationMs) {
}
