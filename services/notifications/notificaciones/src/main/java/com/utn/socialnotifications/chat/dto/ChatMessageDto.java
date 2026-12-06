package com.utn.socialnotifications.chat.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.UUID;

/**
 * Chat message sent or blocked by moderation.
 *
 * @param roomId destination room.
 * @param authorId message author.
 * @param body message body.
 * @param blocked true when moderation rejected the message.
 */
public record ChatMessageDto(
        @JsonProperty("room_id") @NotNull UUID roomId,
        @JsonProperty("author_id") UUID authorId,
        @JsonProperty("body") @NotBlank @Size(max = MAX_BODY_LENGTH) String body,
        @JsonProperty("blocked") boolean blocked) {

    /** Maximum allowed characters in message body. */
    public static final int MAX_BODY_LENGTH = 2000;
}
