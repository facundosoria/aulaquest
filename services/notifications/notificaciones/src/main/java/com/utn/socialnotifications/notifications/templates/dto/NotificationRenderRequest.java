package com.utn.socialnotifications.notifications.templates.dto;

import jakarta.validation.constraints.NotBlank;
import java.util.Collections;
import java.util.Map;

/**
 * Request payload to render a notification template (G02-T08).
 *
 * @param eventType the event type identifier.
 * @param payload event variables map.
 */
@SuppressWarnings("PMD.CommentSize")
public record NotificationRenderRequest(
        @NotBlank(message = "eventType must not be blank")
        String eventType,
        Map<String, Object> payload) {

    /**
     * Returns the payload map or empty map if null.
     *
     * @return non-null payload map.
     */
    @Override
    public Map<String, Object> payload() {
        return payload != null ? Collections.unmodifiableMap(payload) : Collections.emptyMap();
    }
}
