package com.utn.socialnotifications.notifications.model;

/**
 * Rendered content of a notification: what the recipient reads.
 *
 * @param title short headline.
 * @param body notification body.
 * @param metadata raw payload variables, JSON encoded, kept for the templating engine.
 */
@SuppressWarnings("PMD.CommentSize")
public record NotificationContent(String title, String body, String metadata) {
}
