package com.utn.socialnotifications.notifications.channels.webpush;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.Map;

/**
 * Push payload delivered to the client service worker.
 *
 * @param title notification headline.
 * @param body descriptive notification body.
 * @param icon URL or path of notification icon.
 * @param targetUrl action destination URL when user clicks notification.
 * @param data extra custom payload data.
 */
public record WebPushMessage(
        @JsonProperty("title")
        @JsonAlias("title")
        String title,

        @JsonProperty("body")
        @JsonAlias("body")
        String body,

        @JsonProperty("icon")
        @JsonAlias("icon")
        String icon,

        @JsonProperty("target_url")
        @JsonAlias("targetUrl")
        String targetUrl,

        @JsonProperty("data")
        @JsonAlias("data")
        Map<String, Object> data
) {
    /**
     * Compact convenience factory for simple push messages.
     *
     * @param headline title of the notification.
     * @param text descriptive body.
     * @param destination click destination URL.
     * @return constructed message.
     */
    public static WebPushMessage of(final String headline, final String text, final String destination) {
        return new WebPushMessage(headline, text, null, destination, null);
    }
}
