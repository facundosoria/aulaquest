package com.utn.socialnotifications.notifications.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * External payload received from Users MS representing a PASSWORD-CHANGED event.
 *
 * @param userId identifier of the user who changed credentials.
 * @param changedAt ISO-8601 timestamp string when the change occurred.
 * @param trigger trigger flow (e.g. USER_CHANGE, PASSWORD_RESET).
 */
@JsonIgnoreProperties(ignoreUnknown = true)
@SuppressWarnings("PMD.CommentSize")
public record PasswordChangedPayload(
        String userId,
        String changedAt,
        String trigger
) {
}
