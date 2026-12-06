package com.utn.socialnotifications.notifications.channels.webpush;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Response providing the server's VAPID public key for WebPush registration.
 *
 * @param publicKey base64-encoded application server public key.
 */
public record WebPushVapidPublicKeyResponse(
        @JsonProperty("public_key")
        @JsonAlias("publicKey")
        String publicKey
) {
}
