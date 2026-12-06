package com.utn.socialnotifications.notifications.channels.webpush;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/**
 * Request payload from browser service worker registration to subscribe to WebPush.
 *
 * @param endpoint push service delivery endpoint URL.
 * @param keys client encryption keys.
 * @param userAgent browser/device user agent declaration.
 */
public record WebPushSubscriptionRequest(
        @NotBlank
        @JsonProperty("endpoint")
        @JsonAlias("endpoint")
        String endpoint,

        @NotNull
        @Valid
        @JsonProperty("keys")
        @JsonAlias("keys")
        WebPushKeys keys,

        @JsonProperty("user_agent")
        @JsonAlias("userAgent")
        String userAgent
) {
}
