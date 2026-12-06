package com.utn.socialnotifications.notifications.useraccount;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Discord OAuth return values the user sends after authorizing {@code identify}.
 *
 * @param state one-time value issued with the authorize URL.
 * @param code authorization code Discord returned, or blank when Discord omitted it.
 */
public record DiscordUserCallbackRequest(
        @NotBlank @Size(max = MAX_FIELD_LENGTH) String state,
        @NotBlank @Size(max = MAX_FIELD_LENGTH) String code
) {

    /** Maximum allowed characters for callback parameter fields. */
    public static final int MAX_FIELD_LENGTH = 255;
}
