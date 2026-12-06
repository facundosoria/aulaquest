package com.utn.socialnotifications.chat.audio;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.UUID;

/**
 * Audio attachment exposed to the client.
 *
 * @param attachmentId identifier.
 * @param url authenticated download URL.
 * @param mimeType MIME type.
 * @param sizeBytes size.
 * @param durationMs duration, or null.
 */
@SuppressWarnings("PMD.CommentSize")
public record AudioAttachmentResponse(
        @JsonProperty("attachment_id") UUID attachmentId,
        @JsonProperty("url") String url,
        @JsonProperty("mime_type") String mimeType,
        @JsonProperty("size_bytes") long sizeBytes,
        @JsonProperty("duration_ms") Integer durationMs) {

    /**
     * Builds the public response.
     *
     * @param attachment stored attachment.
     * @return response.
     */
    public static AudioAttachmentResponse of(final ChatAudioAttachment attachment) {
        return new AudioAttachmentResponse(attachment.getId(),
                "/api/notifications/chat/attachments/" + attachment.getId(), attachment.getMimeType(),
                attachment.getSizeBytes(), attachment.getDurationMs());
    }
}
