package com.utn.socialnotifications.notifications.templates.cache;

import com.utn.socialnotifications.notifications.templates.model.NotificationTemplate;
import java.util.Optional;

/**
 * Port the render engine (G02-T04) uses to obtain the approved template for an event type. The
 * implementation is transparently backed by the approved-template cache (G02-T10), so the renderer
 * never talks to Redis or the database directly.
 */
@SuppressWarnings("PMD.CommentSize")
public interface ApprovedTemplateResolver {

    /**
     * Resolves the approved template for an event type.
     *
     * @param eventType event type identifier.
     * @return the approved template when one exists.
     */
    Optional<NotificationTemplate> findApproved(String eventType);
}
