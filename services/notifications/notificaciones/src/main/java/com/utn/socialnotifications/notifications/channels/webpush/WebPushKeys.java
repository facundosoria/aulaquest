package com.utn.socialnotifications.notifications.channels.webpush;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotBlank;

/**
 * Client cryptographic keys for W3C WebPush encryption.
 *
 * @param p256dh client public key curve P-256.
 * @param auth authentication secret.
 */
public record WebPushKeys(
        @NotBlank
        @JsonProperty("p256dh")
        @JsonAlias("p256dh")
        String p256dh,

        @NotBlank
        @JsonProperty("auth")
        @JsonAlias("auth")
        String auth
) {
}
