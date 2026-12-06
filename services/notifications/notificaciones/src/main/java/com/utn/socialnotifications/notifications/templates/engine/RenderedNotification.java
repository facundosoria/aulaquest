package com.utn.socialnotifications.notifications.templates.engine;

/**
 * Result of rendering a notification template for an event (G02-T04).
 *
 * @param templateFound whether an approved template was found.
 * @param eventType event type requested.
 * @param templateId identifier of the applied template (null when not found).
 * @param version version of the applied template (0 when not found).
 * @param title rendered title text (null when not found).
 * @param body rendered body text (null when not found).
 */
@SuppressWarnings("PMD.CommentSize")
public record RenderedNotification(
        boolean templateFound,
        String eventType,
        String templateId,
        int version,
        String title,
        String body) {

    /**
     * Builds a result indicating no approved template exists for the event.
     *
     * @param eventType event type that lacked an approved template.
     * @return not-found result.
     */
    public static RenderedNotification notFound(final String eventType) {
        return new RenderedNotification(false, eventType, null, 0, null, null);
    }

    /**
     * Builds a successful rendered result.
     *
     * @param eventType event type.
     * @param templateId template id.
     * @param version template version.
     * @param title rendered title.
     * @param body rendered body.
     * @return successful result.
     */
    public static RenderedNotification success(
            final String eventType,
            final String templateId,
            final int version,
            final String title,
            final String body) {
        return new RenderedNotification(true, eventType, templateId, version, title, body);
    }
}
