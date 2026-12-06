package com.utn.socialnotifications.notifications.channels.inapp;

/**
 * Resolved in-app notification template containing the final message text
 * and optional navigation URL.
 *
 * @param message interpolated notification body ready for persistence.
 * @param targetUrl direct link for the user action, null for security-only events.
 */
public record InAppTemplate(String message, String targetUrl) {
}
