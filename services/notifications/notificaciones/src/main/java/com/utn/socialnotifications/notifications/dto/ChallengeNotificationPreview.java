package com.utn.socialnotifications.notifications.dto;

/**
 * Bell copy of a published desafío, before it is stored.
 * @param title sanitized desafío title.
 * @param body composed notification body.
 * @param targetUrl deep link the bell opens.
 * @param customTextLength characters kept from the docente text.
 * @param customTextMax maximum characters the docente text may keep.
 */
@SuppressWarnings("PMD.CommentSize")
public record ChallengeNotificationPreview(
        String title,
        String body,
        String targetUrl,
        int customTextLength,
        int customTextMax) {
}
