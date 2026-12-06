package com.utn.socialnotifications.notifications.templates.cache;

import com.utn.socialnotifications.notifications.templates.model.NotificationTemplate;
import com.utn.socialnotifications.notifications.templates.repository.NotificationTemplateRepository;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Preloads every approved template into the cache on startup (G02-T10). Fail-open: an unavailable
 * Redis only logs a warning inside the cache service, and entries are populated lazily on the
 * first request instead.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class ApprovedTemplateWarmUp {

    /** Approved-template cache. */
    private final ApprovedTemplateCacheService cache;

    /** Template persistence port. */
    private final NotificationTemplateRepository repository;

    /**
     * Creates the warm-up loader.
     *
     * @param cacheService approved-template cache.
     * @param templateRepository template persistence port.
     */
    public ApprovedTemplateWarmUp(final ApprovedTemplateCacheService cacheService,
                                  final NotificationTemplateRepository templateRepository) {
        this.cache = cacheService;
        this.repository = templateRepository;
    }

    /**
     * Loads all approved templates into the cache once the application is ready.
     */
    @EventListener(ApplicationReadyEvent.class)
    public void warmUp() {
        for (NotificationTemplate template : repository.findAllApproved()) {
            cache.put(template.getEventType(), template);
        }
    }
}
